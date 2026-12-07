package com.dadayiksun.crm.visit.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.visit.domain.BroughtByPhone;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.visit.domain.VisitEditRule;
import com.dadayiksun.crm.visit.domain.VisitRecordedEvent;
import com.dadayiksun.crm.visit.dto.RecordVisitRequest;
import com.dadayiksun.crm.visit.dto.VisitLine;
import com.dadayiksun.crm.visit.repository.VisitRepository;

/**
 * 접종 · 미용 방문 기록 (C8, FR-VIS-001 · 002, API 설계 3-5).
 *
 * <ul>
 *   <li>visit 테이블에만 쓰고 '방문 기록됨' 이벤트만 낸다. cycle · contact를 import하지 않는다 (K13, K17 ①).
 *       듣는 쪽이 없어도 저장은 된다</li>
 *   <li>미용사가 접종을 보내면 403 (T3, POL-ACC-011). 무지개다리 아이면 409 (POL-END-002)</li>
 *   <li>방문 날짜가 없으면 오늘(한국 시간). 오늘보다 뒤면 400 (#148 결정), 생년월일보다 앞이면 400</li>
 *   <li>같은 아이 · 같은 날 · 같은 서비스(접종이면 같은 종류)를 또 넣으면 400 (#148 결정). 같은 날 다른 종류는 된다</li>
 *   <li>기록한 직원 · 시간은 서버가 붙인다 (NFR-DATA-002, POL-DATA-008). 같은 요청 두 번은 IdempotencyFilter(K15)가 막는다</li>
 *   <li>데려온 사람 번호는 숫자만 남겨 그 방문 행에만 저장한다. 보호자 정보는 바꾸지 않는다 (FR-VIS-004, POL-REG-006, #178)</li>
 * </ul>
 */
@Service
public class VisitService {

    static final int MEMO_MAX = 200; // visit.memo VARCHAR(200)과 같다 (POL-DATA-010)

    private final VisitRepository visits;
    private final ApplicationEventPublisher events;
    private final KstClock clock;

    public VisitService(VisitRepository visits, ApplicationEventPublisher events, KstClock clock) {
        this.visits = visits;
        this.events = events;
        this.clock = clock;
    }

    /** 저장한 visit_id. 이 메서드의 트랜잭션이 저장과 cycle 리스너의 일정 변경을 한 번에 커밋한다 (#618) */
    @Transactional
    public long record(long petId, RecordVisitRequest req, CurrentStaff staff) {
        String raw = req.serviceType();
        ServiceType service = ServiceType.parse(raw).orElse(null); // 요청 글자는 여기서 한 번만 바꾼다
        if (service == ServiceType.VACCINE) {
            staff.require(Role.ADMIN, Role.DESK); // 권한 먼저: 미용사에게는 아이가 있는지도 알려 주지 않는다 (PR #220 리뷰)
        }
        VisitRepository.Pet pet = visits.pet(petId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        LocalDateTime now = clock.now();
        LocalDate today = now.toLocalDate();
        LocalDate visitDate = req.visitDate() == null ? today : req.visitDate();
        String memo = req.memo() == null || req.memo().isBlank() ? null : req.memo().strip();
        String broughtBy = BroughtByPhone.normalize(req.broughtByPhone());

        List<ErrorResponse.FieldError> errors = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            errors.add(new ErrorResponse.FieldError("serviceType", ErrorCode.required("구분")));
        } else if (service == null) {
            errors.add(invalid("serviceType"));
        } else if (service == ServiceType.VACCINE) {
            if (req.vaccineTypeId() == null) {
                errors.add(new ErrorResponse.FieldError("vaccineTypeId", ErrorCode.required("접종 종류")));
            } else if (!visits.isSelectableVaccineType(req.vaccineTypeId())) {
                errors.add(invalid("vaccineTypeId"));
            }
        } else if (req.vaccineTypeId() != null) {
            errors.add(invalid("vaccineTypeId")); // 미용에는 접종 종류가 없다 (DB CHECK)
        }
        if (visitDate.isAfter(today) || visitDate.isBefore(pet.birthDate())) {
            // 미래 날짜, 생년월일보다 이른 날짜 (PR #220 리뷰: 접종 계산이 500으로 끝나던 경우). 문구는 공통 문구 (API 설계 7장 14번 · 18번)
            errors.add(invalid("visitDate"));
        }
        if (memo != null && memo.codePointCount(0, memo.length()) > MEMO_MAX) {
            errors.add(invalid("memo"));
        }
        if (!BroughtByPhone.isValid(broughtBy)) {
            errors.add(invalid("broughtByPhone")); // 숫자 9~11자리 (DB 제약 ck_visit_brought_by)
        }
        throwIfAny(errors);

        if (pet.status() == PetStatus.RAINBOW) {
            throw new ApiException(ErrorCode.PET_RAINBOW);
        }
        if (visits.existsSameDay(petId, service, req.vaccineTypeId(), visitDate)) {
            throwIfAny(List.of(invalid("visitDate")));
        }

        long visitId = visits.insert(new VisitRepository.Row(petId, service, req.vaccineTypeId(), visitDate, memo,
                staff.staffId(), now, broughtBy));
        events.publishEvent(new VisitRecordedEvent(visitId));
        return visitId;
    }

    /** 아이의 방문 줄 (통합 타임라인 C9). serviceTypes는 VACCINE · GROOMING 중에서. 보는 직원이 없으면 editable은 늘 false */
    @Transactional(readOnly = true)
    public List<VisitLine> lines(long petId, Collection<String> serviceTypes) {
        return lines(petId, serviceTypes, null);
    }

    /**
     * 보는 직원 기준으로 {@code editable}을 채운 방문 줄 (API 설계 3-5, POL-DATA-006, #178).
     * 데려온 사람 번호는 그대로 준다. 역할에 따라 가리는 것은 조립 자리가 한다 (POL-ACC-011, NFR-SEC-003)
     */
    @Transactional(readOnly = true)
    public List<VisitLine> lines(long petId, Collection<String> serviceTypes, CurrentStaff viewer) {
        LocalDate today = clock.today();
        return visits.lines(petId, serviceTypes).stream()
                .map(r -> new VisitLine(r.visitId(), r.serviceType().name(), r.visitDate(),
                        r.serviceType() == ServiceType.VACCINE ? r.vaccineTypeName() : "미용", r.memo(), r.staffName(),
                        r.createdAt().atZone(KstClock.ZONE).toOffsetDateTime(), r.edited(),
                        viewer != null && VisitEditRule.editable(r.serviceType(), r.createdBy(), r.createdAt(),
                                viewer.staffId(), viewer.role(), today),
                        r.broughtByPhone()))
                .toList();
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
