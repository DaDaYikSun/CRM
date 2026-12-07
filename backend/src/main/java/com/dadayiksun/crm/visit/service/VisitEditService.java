package com.dadayiksun.crm.visit.service;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.common.audit.RecordEditLogWriter;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.common.web.PatchBody;
import com.dadayiksun.crm.visit.domain.BroughtByPhone;
import com.dadayiksun.crm.visit.domain.VisitEditRule;
import com.dadayiksun.crm.visit.repository.VisitRepository;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 방문 기록 수정 {@code PATCH /api/visits/{id}} (C20, FR-COM-004, POL-DATA-006, API 설계 3-5).
 *
 * <ul>
 *   <li>없는 기록 404. 미용사가 접종 기록을 고치려 하면 403 FORBIDDEN (POL-ACC-011, T3)</li>
 *   <li>본인이 남긴 기록이고 남긴 날(한국 시간)이 오늘이어야 한다. 아니면 403 EDIT_NOT_ALLOWED (POL-DATA-006, NFR-SEC-002)</li>
 *   <li>고칠 수 있는 칸은 메모 · 데려온 사람 번호 둘뿐. 다른 칸을 보내면 400. 날짜 · 종류는 주기 완료 · 전환과 이어져 고치지 않으므로
 *       예정일을 다시 계산하지 않는다 (API 설계 3-5 · 7장 4번)</li>
 *   <li>바뀐 칸이 있으면 is_edited = 1, 전 · 후 값을 change_log RECORD_EDIT로 남긴다 (DB 설계 4-14). 바뀐 칸이 없으면 아무것도 쓰지 않는다.
 *       데려온 사람 번호는 이력에 뒤 4자리만 남긴다 (POL-DATA-007, NFR-SEC-003)</li>
 *   <li>데려온 사람 번호는 그 방문 행에만 남고 보호자 정보는 바꾸지 않는다 (FR-VIS-004, POL-REG-006)</li>
 * </ul>
 */
@Service
public class VisitEditService {

    static final String MEMO = "memo";
    static final String BROUGHT_BY = "broughtByPhone";
    private static final Set<String> FIELDS = Set.of(MEMO, BROUGHT_BY);

    private final VisitRepository visits;
    private final RecordEditLogWriter history;
    private final KstClock clock;

    public VisitEditService(VisitRepository visits, RecordEditLogWriter history, KstClock clock) {
        this.visits = visits;
        this.history = history;
        this.clock = clock;
    }

    /** @param edited 고친 뒤 이 기록이 '수정됨'인지 */
    public record Response(long visitId, boolean edited) {
    }

    @Transactional
    public Response edit(long visitId, JsonNode body, CurrentStaff staff) {
        VisitRepository.EditTarget target = visits.forEdit(visitId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!VisitEditRule.roleMayWrite(staff.role(), target.serviceType())) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
        // 기록 시각과 오늘을 같은 시계로 (자정 경계, 한국 시간)
        if (!VisitEditRule.ownSameDay(target.createdBy(), target.createdAt(), staff.staffId(), clock.today())) {
            throw new ApiException(ErrorCode.EDIT_NOT_ALLOWED);
        }

        PatchBody patch = PatchBody.parse(body, FIELDS);
        Map<String, Object> before = new HashMap<>();
        before.put(MEMO, target.memo());
        before.put(BROUGHT_BY, target.broughtByPhone());
        Map<String, Object> after = new LinkedHashMap<>();
        if (patch.has(MEMO)) {
            String memo = patch.get(MEMO) == null || patch.get(MEMO).isBlank() ? null : patch.get(MEMO).strip();
            if (memo != null && memo.codePointCount(0, memo.length()) > VisitService.MEMO_MAX) {
                throw invalid(MEMO);
            }
            after.put(MEMO, memo);
        }
        if (patch.has(BROUGHT_BY)) {
            String phone = BroughtByPhone.normalize(patch.get(BROUGHT_BY));
            if (!BroughtByPhone.isValid(phone)) {
                throw invalid(BROUGHT_BY);
            }
            after.put(BROUGHT_BY, phone);
        }

        RecordEditLogWriter.Changes changes = RecordEditLogWriter.changes(before, after);
        if (changes.isEmpty()) {
            return new Response(visitId, target.edited());
        }
        String memo = after.containsKey(MEMO) ? (String) after.get(MEMO) : target.memo();
        String phone = after.containsKey(BROUGHT_BY) ? (String) after.get(BROUGHT_BY) : target.broughtByPhone();
        visits.updateEdited(visitId, memo, phone, staff.staffId());
        // 바뀌었는지는 전체 번호로 보고, 이력에는 뒤 4자리만 남긴다 (POL-DATA-007, NFR-SEC-003, #326)
        changes.before().computeIfPresent(BROUGHT_BY, (k, v) -> BroughtByPhone.last4((String) v));
        changes.after().computeIfPresent(BROUGHT_BY, (k, v) -> BroughtByPhone.last4((String) v));
        history.log("VISIT", visitId, changes, staff.staffId());
        return new Response(visitId, true);
    }

    private static ApiException invalid(String field) {
        String message = ErrorCode.VALIDATION_FALLBACK_MESSAGE;
        return new ApiException(ErrorCode.VALIDATION_FAILED, message, List.of(new ErrorResponse.FieldError(field, message)));
    }
}
