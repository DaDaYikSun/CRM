package com.dadayiksun.crm.visit.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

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
    /** 요청 번호 형식: 화면이 만든 UUID 같은 무작위 값. 서버는 형식만 본다 (#625) */
    private static final Pattern REQUEST_KEY_FORMAT = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final VisitRepository visits;
    private final ApplicationEventPublisher events;
    private final KstClock clock;

    public VisitService(VisitRepository visits, ApplicationEventPublisher events, KstClock clock) {
        this.visits = visits;
        this.events = events;
        this.clock = clock;
    }

    /** 저장한 visit_id. 요청 번호 없이 저장한다 (번호는 {@link #record(long, RecordVisitRequest, CurrentStaff, String)}) */
    @Transactional
    public long record(long petId, RecordVisitRequest req, CurrentStaff staff) {
        return record(petId, req, staff, null).visitId();
    }

    /**
     * 저장 결과. {@code replayed}가 true면 같은 요청 번호로 이미 저장돼 있어 새로 저장하지 않고 그 방문을 돌려준 것이다 (#625)
     */
    public record Recorded(long visitId, boolean replayed) {
    }

    /**
     * 요청 번호가 있는 저장 (#625). 번호는 화면이 저장 폼마다 만들어 {@code Idempotency-Key} 헤더로 보내는 값이다.
     *
     * <ul>
     *   <li>같은 번호로 저장된 방문이 있으면 새로 저장하지 않고 그 방문을 돌려준다 (replayed = true). 저장은 끝났는데 응답이
     *       실패로 보여 다시 보낸 요청이다. 이벤트도 다시 내지 않아 일정 · 예약 처리가 한 번만 돈다 (POL-RSV-012)</li>
     *   <li>같은 번호인데 내용(아이 · 서비스 · 접종 종류 · 날짜 · 메모 · 데려온 사람)이 다르면 409 IDEMPOTENCY_BODY_CHANGED.
     *       내용이 같다는 것만으로는 같은 방문으로 보지 않는다: 번호가 없거나 다르면 같은 날 중복 막기(400)가 그대로 일한다</li>
     *   <li>번호는 저장된 방문과 함께 DB에 남는다. 서버를 다시 켜도, 앞 요청이 5xx로 끝났어도 판정된다 (K15의 메모리 키와 다르다)</li>
     * </ul>
     *
     * @param requestKey 없으면(null · 빈 글자) 번호 없이 지금처럼 저장. 형식은 영문 · 숫자 · - · _ 64자까지
     */
    @Transactional
    public Recorded record(long petId, RecordVisitRequest req, CurrentStaff staff, String requestKey) {
        String key = requestKey == null || requestKey.isBlank() ? null : requestKey.strip();
        if (key != null && !REQUEST_KEY_FORMAT.matcher(key).matches()) {
            throwIfAny(List.of(invalid("idempotencyKey")));
        }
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

        if (key != null) {
            Optional<VisitRepository.Saved> earlier = visits.findByRequestKey(key);
            if (earlier.isPresent()) {
                // 아이 행은 위에서 이미 잠갔다: 거의 동시에 온 같은 번호 두 요청은 한 줄로 서서 둘째가 첫째의 방문을 받는다
                return replay(earlier.get(), petId, service, req, visitDate, memo, broughtBy);
            }
        }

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
                staff.staffId(), now, broughtBy, key));
        events.publishEvent(new VisitRecordedEvent(visitId));
        return new Recorded(visitId, false);
    }

    /** 같은 번호의 재전송이면 저장된 방문을, 내용이 다르면 409를 낸다. 날짜는 화면이 보냈을 때만 맞춘다 (안 보내면 '오늘'이라 날마다 달라진다) */
    private static Recorded replay(VisitRepository.Saved saved, long petId, ServiceType service, RecordVisitRequest req,
                                   LocalDate visitDate, String memo, String broughtBy) {
        boolean same = saved.petId() == petId && saved.serviceType() == service
                && Objects.equals(saved.vaccineTypeId(), req.vaccineTypeId())
                && (req.visitDate() == null || saved.visitDate().equals(visitDate))
                && Objects.equals(saved.memo(), memo) && Objects.equals(saved.broughtByPhone(), broughtBy);
        if (!same) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_BODY_CHANGED);
        }
        return new Recorded(saved.visitId(), true);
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
