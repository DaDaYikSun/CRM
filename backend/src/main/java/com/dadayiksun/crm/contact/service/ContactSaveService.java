package com.dadayiksun.crm.contact.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.contact.domain.ContactEditRule;
import com.dadayiksun.crm.contact.domain.ContactMethod;
import com.dadayiksun.crm.contact.domain.ContactResult;
import com.dadayiksun.crm.contact.domain.FollowUpRule;
import com.dadayiksun.crm.contact.domain.HouseholdRule;
import com.dadayiksun.crm.contact.domain.TalkedWith;
import com.dadayiksun.crm.contact.dto.SaveContactRequest;
import com.dadayiksun.crm.contact.repository.ContactLogRepository;
import com.dadayiksun.crm.contact.repository.ContactQuery;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.reservation.service.ReservationCommands;

/**
 * 연락 결과 저장 (C13, FR-CNT-002, API 설계 3-6).
 *
 * <ul>
 *   <li>예정 항목마다 한 행, 같은 {@code contact_group_id} (POL-CNT-002). 결과는 5가지만 (NFR-DATA-003)</li>
 *   <li>예정은 이 보호자 아이의 진행 중 주기여야 한다. 아니면 400. 무지개다리 아이면 409 PET_RAINBOW</li>
 *   <li>다음 연락 예정일은 '전화 안 받음' 행에만 남기고, 비었으면 내일(한국 시간)로 채운다 (POL-TGT-006). 오늘보다 앞이면 400</li>
 *   <li>같은 트랜잭션에서 C14 후속 처리를 부른다. schedule · guardian은 쓰지 않는다 (K17 ①)</li>
 *   <li>같은 요청 두 번은 {@code IdempotencyFilter}(K15)가 막는다. 응답 값은 트랜잭션 안에서 다 정한다 (#193)</li>
 *   <li>같은 집 일괄 적용({@code applyToHousehold}, FR-CNT-006): 켜면 같은 집 다른 아이의 진행 중 주기에도 같은 결과를 같은 묶음으로 남긴다.
 *       기본 꺼짐 (POL-CNT-004). 무지개다리 · 보류 아이는 빠지고, 항목 결과가 섞여 있으면 400 ({@link HouseholdRule})</li>
 *   <li>통화한 사람({@code talkedWith})은 전화 기록에만 남긴다. 문자면 보낸 값이 있어도 null로 저장한다 (POL-CNT-003, #361)</li>
 *   <li>'예약함'에서 함께 잡는 예약({@code reservations}, #434): 같은 트랜잭션에서 예약 주인 인터페이스
 *       {@link ReservationCommands}를 부른다 (K17). 겹침 · 영업시간 검사가 실패하면 연락 기록도 되돌린다 (POL-RSV-011 · 014)</li>
 * </ul>
 */
@Service
public class ContactSaveService {

    static final int MEMO_MAX = 200;

    private final ContactQuery query;
    private final ContactLogRepository logs;
    private final ContactFollowUpService followUp;
    private final KstClock clock;
    private final ReservationCommands reservations;

    public ContactSaveService(ContactQuery query, ContactLogRepository logs, ContactFollowUpService followUp,
                              KstClock clock, ReservationCommands reservations) {
        this.query = query;
        this.logs = logs;
        this.followUp = followUp;
        this.clock = clock;
        this.reservations = reservations;
    }

    /** 저장한 묶음과 후속 처리 결과. 응답과 커밋 뒤 문자 보내기는 {@link ContactSmsDispatcher}가 한다 (K21) */
    public record Saved(String contactGroupId, ContactFollowUpService.Outcome followUp) {
    }

    // READ COMMITTED: 예약을 함께 잡을 때 잠금을 얻은 뒤의 읽기(주기 상태 · 예약 설정 · 같은 날 예약)가 커밋된 최신 값을 본다.
    // 예약 쪽 메서드의 격리 수준은 이 트랜잭션에 들어가면 쓰이지 않으므로 여기서 정한다 (PR #487 CodeRabbit 리뷰, #326와 같은 이유)
    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Saved save(SaveContactRequest req, long staffId) {
        List<ErrorResponse.FieldError> errors = new ArrayList<>();
        if (req.guardianId() == null) {
            errors.add(required("guardianId", "보호자"));
        }
        if (req.method() == null || req.method().isBlank()) {
            errors.add(required("method", "연락 방법"));
        } else if (ContactMethod.parse(req.method()).isEmpty()) {
            errors.add(invalid("method"));
        }
        ContactMethod method = ContactMethod.parse(req.method()).orElse(null);
        if (req.talkedWith() != null && TalkedWith.parse(req.talkedWith()).isEmpty()) {
            errors.add(invalid("talkedWith"));
        }
        // 통화한 사람은 전화 기록에만 남긴다 (POL-CNT-003, API 설계 3-6 '문자면 null', #361). 문자면 받은 값을 버린다
        String talkedWith = ContactEditRule.talkedWithEditable(method) ? req.talkedWith() : null;
        String memo = req.memo() == null || req.memo().isBlank() ? null : req.memo().strip();
        if (memo != null && memo.codePointCount(0, memo.length()) > MEMO_MAX) {
            errors.add(invalid("memo"));
        }
        List<SaveContactRequest.Item> items = req.items() == null ? List.of() : req.items();
        if (items.isEmpty()) {
            errors.add(required("items", "연락 결과"));
        }
        Set<Long> seen = new HashSet<>();
        List<ContactResult> results = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            SaveContactRequest.Item item = items.get(i);
            if (item == null || item.scheduleId() == null || !seen.add(item.scheduleId())) {
                errors.add(invalid("items[" + i + "].scheduleId"));
            }
            Optional<ContactResult> result = item == null ? Optional.empty() : ContactResult.parse(item.result());
            if (item == null || item.result() == null) {
                errors.add(required("items[" + i + "].result", "연락 결과"));
            } else if (result.isEmpty()) {
                errors.add(invalid("items[" + i + "].result"));
            }
            results.add(result.orElse(null));
        }
        LocalDateTime now = clock.now(); // 기록 시각과 날짜 계산을 같은 값으로 (자정 경계)
        LocalDate today = now.toLocalDate();
        if (req.nextContactDate() != null && req.nextContactDate().isBefore(today)) {
            errors.add(invalid("nextContactDate"));
        }
        // 같은 집 일괄 적용은 기본 꺼짐 (POL-CNT-004). 켰으면 항목 결과가 모두 같아야 다른 아이에게 남길 결과가 정해진다
        boolean applyToHousehold = Boolean.TRUE.equals(req.applyToHousehold());
        Optional<ContactResult> shared = HouseholdRule.sharedResult(results);
        if (applyToHousehold && !results.isEmpty() && !results.contains(null) && shared.isEmpty()) {
            errors.add(invalid("applyToHousehold"));
        }
        throwIfAny(errors);

        Map<Long, ContactQuery.OpenSchedule> open = query.openSchedules(seen).stream()
                .collect(Collectors.toMap(ContactQuery.OpenSchedule::scheduleId, Function.identity()));
        boolean allOwned = seen.stream().allMatch(id -> open.containsKey(id)
                && open.get(id).guardianId() == req.guardianId());
        if (!allOwned) {
            throwIfAny(List.of(invalid("items")));
        }
        List<ReservationCommands.Draft> drafts = reservationDrafts(req, items, results, open);
        // 연락 기록 INSERT가 주기 행에 잠금(외래 키)을 걸기 전에 예약 쓰기 → 아이 행을 먼저 잡는다. 방문 기록(아이 → 주기)과
        // 순서가 같아야 교착하지 않는다 (PR #459 · #466 CodeRabbit 리뷰, DB 설계 4-16 아래). 예약 없는 평범한 저장도 아이 행을
        // 먼저 잡되, 예약 설정 행 잠금은 예약을 함께 잡을 때만 건다: 연락만 저장할 때 예약 쓰기와 줄 서지 않게 (#638, PR #648 리뷰)
        // 같은 집 일괄 적용이면 형제 아이에게도 연락 행을 넣으므로 형제 아이도 먼저 잠근다. 형제 주기만 잠그면
        // 형제를 평범하게 저장하는 쪽(아이 → 주기)과 거꾸로 잡혀 교착한다 (PR #648 CodeRabbit 리뷰).
        // 형제는 일괄 적용 범위에 주기가 있는 아이만: 넣을 주기가 없는 형제까지 기다리지 않게 (#657)
        LocalDate weekEnd = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)); // 주 끝은 저장 시작 날짜 기준 (자정 경계)
        Set<Long> petIdSet = open.values().stream().map(ContactQuery.OpenSchedule::petId)
                .collect(Collectors.toCollection(TreeSet::new));
        if (applyToHousehold) {
            petIdSet.addAll(query.householdPetIds(req.guardianId(), weekEnd));
        }
        List<Long> petIds = List.copyOf(petIdSet);
        if (drafts.isEmpty()) {
            query.lockPets(petIds);
        } else {
            reservations.lockBeforeContact(petIds);
        }
        if (open.values().stream().anyMatch(s -> !s.petActive())) {
            throw new ApiException(ErrorCode.PET_RAINBOW);
        }
        // 수신 동의가 없으면 문자 연락 기록도 남기지 않는다 (POL-REG-010, 화면 설계 SCR-S04-03). 화면은 버튼을 끄기만 한다
        if (ContactMethod.parse(req.method()).orElse(null) == ContactMethod.SMS
                && !query.guardian(req.guardianId()).map(g -> g.smsAgreed()).orElse(false)) {
            throw new ApiException(ErrorCode.SMS_NOT_AGREED);
        }

        String groupId = UUID.randomUUID().toString();
        LocalDate retryDefault = today.plusDays(FollowUpRule.NO_ANSWER_RETRY_DAYS);
        // 같은 집 일괄 적용이면 형제 일정 행 잠금을 요청 행 INSERT보다 먼저 얻는다. INSERT의 외래 키 공유 잠금과 순서가 엇갈려
        // 같은 보호자의 두 저장이 교착되지 않게 (PR #310 리뷰). 먼저 잠근 아이의 주기만 받는다 (#657)
        List<HouseholdRule.Schedule> household = applyToHousehold
                ? query.householdSchedules(req.guardianId(), weekEnd, petIds)
                : List.of();
        // 잠금을 기다리는 사이 같은 아이의 방문 저장이 주기를 끝냈을 수 있다: 잠가 읽어 아직 열린 주기만 받는다.
        // 끝난 주기에 연락 기록과 예약을 잇지 않는다 (PR #487 리뷰). 같은 집 주기 잠금 뒤에 해야 두 저장이 주기 행을
        // 같은 순서(같은 집 → 요청)로 잡아 교착하지 않는다 (PR #481 CodeRabbit 리뷰)
        // 평범한 저장도 INSERT 전에 주기를 잠근다: 뒤 후속 처리의 FOR UPDATE가 INSERT의 공유 잠금을 올리다 두 저장이 서로 기다리지 않게 (#638)
        if (query.lockOpenScheduleIds(seen).size() != seen.size()) {
            throwIfAny(List.of(invalid("items")));
        }
        Map<Long, Long> logIdBySchedule = new HashMap<>();
        for (int i = 0; i < items.size(); i++) {
            ContactQuery.OpenSchedule s = open.get(items.get(i).scheduleId());
            ContactResult result = results.get(i);
            LocalDate next = nextContactDate(result, req.nextContactDate(), retryDefault);
            logIdBySchedule.put(s.scheduleId(), logs.insert(new ContactLogRepository.Row(groupId, req.guardianId(),
                    s.petId(), s.scheduleId(), req.method(), result.name(), talkedWith, memo, next, now, staffId)));
        }
        // 예약은 아이 × 서비스마다 하나. 연결할 연락 행은 그 묶음의 첫 항목 행 (DB 설계 4-15). 실패하면 ApiException으로 모두 되돌린다
        for (int i = 0; i < drafts.size(); i++) {
            Long firstSchedule = req.reservations().get(i).scheduleIds().get(0);
            reservations.create(drafts.get(i), logIdBySchedule.get(firstSchedule), staffId);
        }
        if (applyToHousehold) {
            // 같은 집 다른 아이의 진행 중 주기에도 같은 결과를 같은 묶음으로 남긴다 (FR-CNT-006, API 설계 3-6).
            // 무지개다리 · 보류 아이와, 전화 안 받음이면 이번에 2일차가 되는 주기는 빠진다 (HouseholdRule). 후속 처리(C14)도 같은 묶음이라 함께 받는다
            ContactResult result = shared.orElseThrow();
            Set<Long> requestedPets = open.values().stream().map(ContactQuery.OpenSchedule::petId)
                    .collect(Collectors.toSet());
            LocalDate next = nextContactDate(result, req.nextContactDate(), retryDefault);
            for (HouseholdRule.Schedule s : HouseholdRule.extraSchedules(
                    household, requestedPets, today, result)) {
                logs.insert(new ContactLogRepository.Row(groupId, req.guardianId(), s.petId(), s.scheduleId(),
                        req.method(), result.name(), talkedWith, memo, next, now, staffId));
            }
        }
        return new Saved(groupId, followUp.apply(groupId));
    }

    /**
     * '예약함'에서 함께 잡는 예약 검사 (#434, API 설계 3-6). 한 줄의 scheduleIds는 이번 items에서 '예약함'을 고른
     * 그 아이 · 그 서비스의 항목이어야 하고, 한 항목은 한 줄에만. 접종 종류는 그 주기들에서 정한다 (POL-RSV-014)
     */
    private static List<ReservationCommands.Draft> reservationDrafts(SaveContactRequest req,
            List<SaveContactRequest.Item> items, List<ContactResult> results, Map<Long, ContactQuery.OpenSchedule> open) {
        List<SaveContactRequest.Reservation> rows = req.reservations() == null ? List.of() : req.reservations();
        Set<Long> booked = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            if (results.get(i) == ContactResult.BOOKED) {
                booked.add(items.get(i).scheduleId());
            }
        }
        List<ErrorResponse.FieldError> errors = new ArrayList<>();
        Set<Long> used = new HashSet<>();
        Set<String> groups = new HashSet<>();
        List<ReservationCommands.Draft> drafts = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            SaveContactRequest.Reservation r = rows.get(i);
            List<Long> ids = r == null || r.scheduleIds() == null ? List.of() : r.scheduleIds();
            ServiceType service = r == null ? null : ServiceType.parse(r.serviceType()).orElse(null);
            boolean ok = r != null && r.petId() != null && service != null && !ids.isEmpty()
                    && groups.add(r.petId() + ":" + service)
                    && ids.stream().allMatch(id -> booked.contains(id) && used.add(id)
                            && open.get(id).petId() == r.petId() && open.get(id).serviceType() == service);
            if (!ok) {
                errors.add(invalid("reservations[" + i + "].scheduleIds"));
                continue;
            }
            List<Long> vaccineTypes = service == ServiceType.VACCINE
                    ? ids.stream().map(id -> open.get(id).vaccineTypeId()).distinct().toList()
                    : List.of();
            Long groomer = service == ServiceType.GROOMING ? r.groomerStaffId() : null; // 접종이면 무시 (API 설계 3-6)
            drafts.add(new ReservationCommands.Draft(r.petId(), r.serviceType(), vaccineTypes, r.reservedOn(),
                    r.startTime(), groomer, r.memo()));
        }
        throwIfAny(errors);
        return drafts;
    }

    /** 다음 연락 예정일은 '전화 안 받음' 행에만 남긴다. 예약함 · 거절 행에 남으면 #154가 그 항목을 목록에서 미룬다 */
    private static LocalDate nextContactDate(ContactResult result, LocalDate requested, LocalDate retryDefault) {
        return result != ContactResult.NO_ANSWER ? null : requested != null ? requested : retryDefault;
    }

    private static ErrorResponse.FieldError required(String field, String label) {
        return new ErrorResponse.FieldError(field, ErrorCode.required(label));
    }

    private static ErrorResponse.FieldError invalid(String field) {
        return new ErrorResponse.FieldError(field, ErrorCode.VALIDATION_FALLBACK_MESSAGE);
    }

    private static void throwIfAny(List<ErrorResponse.FieldError> errors) {
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors.get(0).message(), List.copyOf(errors));
        }
    }
}
