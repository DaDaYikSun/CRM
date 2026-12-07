package com.dadayiksun.crm.contact.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.audit.RecordEditLogWriter;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.common.web.PatchBody;
import com.dadayiksun.crm.contact.domain.ContactEditRule;
import com.dadayiksun.crm.contact.domain.ContactMethod;
import com.dadayiksun.crm.contact.domain.TalkedWith;
import com.dadayiksun.crm.contact.repository.ContactEditRepository;
import com.dadayiksun.crm.cycle.domain.ContactState;
import com.dadayiksun.crm.cycle.domain.Schedule;
import com.dadayiksun.crm.cycle.service.ScheduleContactUpdater;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 연락 기록 수정 {@code PATCH /api/contacts/{id}} (C20, FR-COM-004, POL-DATA-006, API 설계 3-6).
 *
 * <ul>
 *   <li>관리자 · 데스크만 (T3, RoleAccessRules 기본값). 없는 기록 404</li>
 *   <li>본인이 남긴 기록이고 남긴 날(한국 시간)이 오늘이어야 한다. 아니면 403 EDIT_NOT_ALLOWED (POL-DATA-006, NFR-SEC-002)</li>
 *   <li>고칠 수 있는 칸은 메모 · 통화한 사람 · 다음 연락 예정일 셋. 결과 · 방법은 후속 처리 · 지표와 이어져 고치지 않는다 (API 설계 7장 4번).
 *       통화한 사람은 전화 기록만, 다음 연락 예정일은 '전화 안 받음' 행만 고친다 ({@link ContactEditRule})</li>
 *   <li>다음 연락 예정일을 고치면 같은 트랜잭션에서 그 주기의 {@code schedule.next_contact_date}도 cycle 인터페이스로 고친다
 *       (DB 4-10, C12). 이 행이 그 주기의 마지막 결과이고 주기가 아직 '전화 안 받음'으로 열려 있을 때만: 그 뒤에 다른 결과를
 *       남겼으면 주기의 다음 연락일은 그 결과가 정한 값이다</li>
 *   <li>바뀐 칸이 있으면 is_edited = 1, 전 · 후 값을 change_log RECORD_EDIT로 남긴다 (DB 설계 4-14)</li>
 * </ul>
 */
@Service
public class ContactEditService {

    static final String MEMO = "memo";
    static final String TALKED_WITH = "talkedWith";
    static final String NEXT_CONTACT_DATE = "nextContactDate";
    private static final Set<String> FIELDS = Set.of(MEMO, TALKED_WITH, NEXT_CONTACT_DATE);

    private final ContactEditRepository contacts;
    private final ScheduleContactUpdater schedules;
    private final RecordEditLogWriter history;
    private final KstClock clock;

    public ContactEditService(ContactEditRepository contacts, ScheduleContactUpdater schedules,
                              RecordEditLogWriter history, KstClock clock) {
        this.contacts = contacts;
        this.schedules = schedules;
        this.history = history;
        this.clock = clock;
    }

    /** @param edited 고친 뒤 이 기록이 '수정됨'인지 */
    public record Response(long contactLogId, boolean edited) {
    }

    // READ COMMITTED: 문장마다 그때까지 커밋된 값을 본다. 주기 잠금(forEdit)을 기다리는 동안 다른 직원이 커밋한 결과를
    // scheduleState의 '마지막 결과' 판정이 보게 한다. REPEATABLE READ(기본)는 첫 읽기 때 정한 스냅샷을 봐
    // 주기 다음 연락일을 덮어쓸 수 있다 (C12, #326)
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Response edit(long contactLogId, JsonNode body, long staffId) {
        ContactEditRepository.EditTarget target = contacts.forEdit(contactLogId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        LocalDate today = clock.today();
        if (!ContactEditRule.ownSameDay(target.createdBy(), target.contactedAt(), staffId, today)) {
            throw new ApiException(ErrorCode.EDIT_NOT_ALLOWED);
        }

        PatchBody patch = PatchBody.parse(body, FIELDS);
        Map<String, Object> before = new HashMap<>();
        before.put(MEMO, target.memo());
        before.put(TALKED_WITH, target.talkedWith());
        before.put(NEXT_CONTACT_DATE, target.nextContactDate() == null ? null : target.nextContactDate().toString());
        Map<String, Object> after = new LinkedHashMap<>();
        if (patch.has(MEMO)) {
            String memo = patch.get(MEMO) == null || patch.get(MEMO).isBlank() ? null : patch.get(MEMO).strip();
            if (memo != null && memo.codePointCount(0, memo.length()) > ContactSaveService.MEMO_MAX) {
                throw invalid(MEMO);
            }
            after.put(MEMO, memo);
        }
        if (patch.has(TALKED_WITH)) {
            String talkedWith = patch.get(TALKED_WITH);
            boolean ok = talkedWith == null || TalkedWith.parse(talkedWith).isPresent();
            if (!ok || (talkedWith != null && !ContactEditRule.talkedWithEditable(ContactMethod.parse(target.method()).orElse(null)))) {
                throw invalid(TALKED_WITH);
            }
            after.put(TALKED_WITH, talkedWith);
        }
        LocalDate next = target.nextContactDate();
        if (patch.has(NEXT_CONTACT_DATE)) {
            if (!ContactEditRule.nextContactDateEditable(target.result())) {
                throw invalid(NEXT_CONTACT_DATE);
            }
            if (patch.get(NEXT_CONTACT_DATE) == null || patch.get(NEXT_CONTACT_DATE).isBlank()) {
                throw ApiException.required(NEXT_CONTACT_DATE, "다음 연락 예정일");
            }
            next = parseDate(patch.get(NEXT_CONTACT_DATE));
            if (next.isBefore(today)) {
                throw invalid(NEXT_CONTACT_DATE); // 저장 때와 같다: 오늘보다 앞은 안 된다 (ContactSaveService)
            }
            after.put(NEXT_CONTACT_DATE, next.toString());
        }

        RecordEditLogWriter.Changes changes = RecordEditLogWriter.changes(before, after);
        if (changes.isEmpty()) {
            return new Response(contactLogId, target.edited());
        }
        String memo = after.containsKey(MEMO) ? (String) after.get(MEMO) : target.memo();
        String talkedWith = after.containsKey(TALKED_WITH) ? (String) after.get(TALKED_WITH) : target.talkedWith();
        contacts.updateEdited(contactLogId, talkedWith, memo, next, staffId);
        if (changes.after().containsKey(NEXT_CONTACT_DATE)) {
            moveScheduleNextContact(target, next);
        }
        history.log("CONTACT_LOG", contactLogId, changes, staffId);
        return new Response(contactLogId, true);
    }

    /** 그 주기가 아직 이 '전화 안 받음' 결과를 따르고 있으면 주기의 다음 연락 예정일도 옮긴다 (C12, 상태 · 횟수는 그대로) */
    private void moveScheduleNextContact(ContactEditRepository.EditTarget target, LocalDate next) {
        contacts.scheduleState(target.scheduleId(), target.contactLogId())
                .filter(s -> s.status() == Schedule.Status.OPEN && s.contactState() == ContactState.NO_ANSWER && s.latestResult())
                .ifPresent(s -> schedules.update(target.scheduleId(), s.contactState(), s.noAnswerCount(), next));
    }

    private static LocalDate parseDate(String raw) {
        try {
            return LocalDate.parse(raw.strip());
        } catch (DateTimeParseException e) {
            throw invalid(NEXT_CONTACT_DATE);
        }
    }

    private static ApiException invalid(String field) {
        String message = ErrorCode.VALIDATION_FALLBACK_MESSAGE;
        return new ApiException(ErrorCode.VALIDATION_FAILED, message, List.of(new ErrorResponse.FieldError(field, message)));
    }
}
