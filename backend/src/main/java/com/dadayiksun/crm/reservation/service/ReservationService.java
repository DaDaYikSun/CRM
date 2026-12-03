package com.dadayiksun.crm.reservation.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.reservation.domain.ReservationBookedEvent;
import com.dadayiksun.crm.reservation.domain.ReservationNoShowMarkedEvent;
import com.dadayiksun.crm.reservation.domain.ReservationRules;
import com.dadayiksun.crm.reservation.domain.ReservationSettings;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.Groomer;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.ReservationLine;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.SettingsResponse;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.VaccineType;
import com.dadayiksun.crm.reservation.repository.ReservationRepository;

/**
 * 예약 만들기 · 고치기 · 취소 · 예약표 (FR-RSV-001~003, API 설계 3-11, #431). 날짜 · 시각은 한국 시간.
 *
 * <ul>
 *   <li>끝 시각은 서버가 정한다: 접종은 설정값, 미용은 아이 털 유형의 설정값 (POL-RSV-006). 설정을 바꿔도 잡힌 예약은 그대로</li>
 *   <li>30분 칸 · 영업시간 · 쉬는 요일 · 지난 시간 · 2개월 → RESERVATION_OUT_OF_HOURS (POL-RSV-004 · 005 · 021)</li>
 *   <li>겹침은 그 날짜 '예약됨' 행을 잠근 뒤 센다 → RESERVATION_CONFLICT (POL-RSV-007 · 008, DB 설계 4-16 아래)</li>
 *   <li>지우지 않고 상태로 남긴다. 예약 날짜 당일 취소는 '당일 취소' (POL-RSV-009)</li>
 *   <li>역할 검사: 만들기 · 고치기 · 취소는 데스크 · 관리자 (RoleAccessRules 기본, POL-RSV-002). 미용사 예약표 보기는 #432</li>
 * </ul>
 */
@Service
public class ReservationService implements ReservationCommands {

    static final int MEMO_MAX = 200; // reservation.memo VARCHAR(200)
    /** 예약표 한 번에 보는 날 수 (주간 = 7일, API 설계 3-11 [제안]) */
    static final int MAX_RANGE_DAYS = 7;
    private static final Set<String> SERVICE_TYPES = Set.of("VACCINE", "GROOMING");
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private final ReservationRepository reservations;
    private final ReservationSettingsReader settingsReader;
    private final KstClock clock;
    private final ApplicationEventPublisher events;

    public ReservationService(ReservationRepository reservations, ReservationSettingsReader settingsReader,
            KstClock clock, ApplicationEventPublisher events) {
        this.reservations = reservations;
        this.settingsReader = settingsReader;
        this.clock = clock;
        this.events = events;
    }

    /**
     * 연락 저장이 예약을 만들기 전에 부른다: 주기 행을 잠그기 전에 설정 → 아이 행을 먼저 잡아, 방문 기록(아이 → 주기)과
     * 같은 순서로 맞춘다 (PR #459 · #466 CodeRabbit 리뷰). 아이 id 순서로 잠가 연락 저장끼리도 같은 순서다
     */
    @Override
    @Transactional
    public void lockBeforeContact(java.util.Collection<Long> petIds) {
        lockWrites();
        petIds.stream().distinct().sorted().forEach(id -> lockSafe(() -> reservations.pet(id)));
    }

    @Override
    @Transactional
    public Created create(Draft d, Long contactLogId, long staffId) {
        List<ErrorResponse.FieldError> errors = new ArrayList<>();
        if (d.serviceType() == null || d.serviceType().isBlank()) {
            errors.add(new ErrorResponse.FieldError("serviceType", ErrorCode.required("구분")));
        } else if (!SERVICE_TYPES.contains(d.serviceType())) {
            errors.add(invalid("serviceType"));
        }
        String memo = checkFields(d, d.serviceType(), errors);
        throwIfAny(errors);

        lockWrites();
        ReservationRepository.PetInfo pet = reservations.pet(d.petId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if ("RAINBOW".equals(pet.status())) {
            throw new ApiException(ErrorCode.PET_RAINBOW);
        }
        LocalTime end = checkTime(d.serviceType(), pet.coatCode(), d.petId(), d.reservedOn(), d.startTime(),
                groomerOf(d), null, null);
        long id = lockSafe(() -> reservations.insert(new ReservationRepository.NewRow(d.petId(), pet.guardianId(),
                d.serviceType(), d.reservedOn(), d.startTime(), end, groomerOf(d), memo, contactLogId, staffId)));
        if ("VACCINE".equals(d.serviceType())) {
            reservations.replaceVaccineTypes(id, d.vaccineTypeIds());
        }
        if (contactLogId == null) {
            events.publishEvent(new ReservationBookedEvent(id, d.petId(), d.serviceType(),
                    "VACCINE".equals(d.serviceType()) ? d.vaccineTypeIds() : List.of()));
        }
        return new Created(id, end);
    }

    /** 날짜 · 시각 · 담당 미용사 · 메모 · 접종 종류를 고친다. 아이 · 서비스는 바꾸지 않는다 (API 설계 3-11) */
    @Transactional
    public LocalTime update(long reservationId, Draft d, long staffId) {
        // 잠금 순서는 어디서나 설정 → 아이 → 예약 행 (만들기 · 방문 기록 · 노쇼와 같게). 예약 행을 아이보다 먼저 잡으면
        // 같은 아이의 방문 기록(아이 → 예약)과 서로 기다려 교착한다 (PR #458 · #460 신아림 리뷰). 예약의 아이는 바뀌지 않아
        // 잠그지 않고 먼저 읽는다
        lockWrites();
        long petId = reservations.petIdOf(reservationId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        ReservationRepository.PetInfo pet = lockSafe(() -> reservations.pet(petId))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        ReservationRepository.Current cur = lockSafe(() -> reservations.lockById(reservationId))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!"BOOKED".equals(cur.status())) {
            throw new ApiException(ErrorCode.RESERVATION_NOT_BOOKED);
        }
        List<ErrorResponse.FieldError> errors = new ArrayList<>();
        String memo = checkFields(d, cur.serviceType(), errors);
        throwIfAny(errors);
        if ("RAINBOW".equals(pet.status())) {
            throw new ApiException(ErrorCode.PET_RAINBOW);
        }
        Draft fixed = new Draft(cur.petId(), cur.serviceType(), d.vaccineTypeIds(), d.reservedOn(), d.startTime(),
                d.groomerStaffId(), d.memo());
        // 날짜 · 시작 시각이 그대로면 저장된 끝 시각을 둔다: 메모 · 담당 미용사만 고쳐도 지금 설정으로 끝 시각이 바뀌지 않게
        // (POL-RSV-006, PR #458 CodeRabbit 리뷰). 담당 미용사까지 그대로면 차지한 자리가 안 바뀌어 겹침 · 정원도 다시 보지 않는다:
        // 정원을 줄인 뒤에도 이미 잡힌 예약의 메모 · 접종 종류는 고칠 수 있다 (POL-RSV-006, PR #466 CodeRabbit 리뷰)
        boolean sameTime = d.reservedOn().equals(cur.reservedOn()) && d.startTime().equals(cur.start());
        boolean samePlace = sameTime && java.util.Objects.equals(groomerOf(fixed), cur.groomerStaffId());
        LocalTime end = samePlace ? cur.end()
                : checkTime(cur.serviceType(), pet.coatCode(), cur.petId(), d.reservedOn(), d.startTime(),
                        groomerOf(fixed), reservationId, sameTime ? cur.end() : null);
        lockSafe(() -> {
            reservations.updateTime(reservationId, d.reservedOn(), d.startTime(), end, groomerOf(fixed), memo, staffId);
            return null;
        });
        if ("VACCINE".equals(cur.serviceType())) {
            reservations.replaceVaccineTypes(reservationId, d.vaccineTypeIds());
        }
        return end;
    }

    /** 취소. 예약 날짜가 오늘(한국 날짜)이면 '당일 취소' (POL-RSV-009) */
    @Transactional
    public String cancel(long reservationId, long staffId) {
        ReservationRepository.Current cur = reservations.lockById(reservationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!"BOOKED".equals(cur.status())) {
            throw new ApiException(ErrorCode.RESERVATION_NOT_BOOKED);
        }
        LocalDateTime now = clock.now();
        String status = cur.reservedOn().equals(now.toLocalDate()) ? "CANCELED_SAME_DAY" : "CANCELED";
        reservations.cancel(reservationId, status, now, staffId);
        return status;
    }

    /**
     * 노쇼 표시 (POL-RSV-010, FR-RSV-004, #436). '예약됨'만. 시작 + 30분 전에도 데스크가 표시할 수 있다 (자동으로 바꾸지 않을 뿐,
     * API 설계 3-11 [제안]). '노쇼 표시됨'을 내면 contact가 열린 주기를 다음 날 연락 대상으로 돌린다. 다음 연락일을 돌려준다
     */
    @Transactional
    public LocalDate markNoShow(long reservationId, long staffId) {
        // 아이 → 예약 행 순서로 잠근다: 같은 아이의 방문 기록(아이 → 주기 → 예약)과 같은 순서 (PR #458 · #460 신아림 리뷰)
        long petId = reservations.petIdOf(reservationId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        lockSafe(() -> reservations.pet(petId));
        ReservationRepository.Current cur = lockSafe(() -> reservations.lockById(reservationId))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!"BOOKED".equals(cur.status())) {
            throw new ApiException(ErrorCode.RESERVATION_NOT_BOOKED);
        }
        LocalDateTime now = clock.now();
        // 날짜가 아직 안 된 예약은 노쇼일 수 없다: 실수로 누르면 주기가 다음 날 오늘 탭에 올라오고 노쇼 지표도 섞인다
        // (POL-RSV-010, PR #461 신아림 리뷰). 같은 날 시작 + 30분 전 표시는 막지 않는다 [제안]
        if (cur.reservedOn().isAfter(now.toLocalDate())) {
            throwIfAny(List.of(invalid("reservedOn")));
        }
        reservations.markNoShow(reservationId, now, staffId);
        List<Long> types = "VACCINE".equals(cur.serviceType())
                ? reservations.vaccineTypes(List.of(reservationId)).stream()
                        .map(ReservationRepository.VaccineTypeName::vaccineTypeId).toList()
                : List.of();
        boolean stillBooked = reservations.hasOtherBooked(cur.petId(), cur.serviceType(), now.toLocalDate(),
                reservationId);
        events.publishEvent(new ReservationNoShowMarkedEvent(reservationId, cur.petId(), cur.serviceType(), types,
                now.toLocalDate(), stillBooked));
        return now.toLocalDate().plusDays(1);
    }

    /** 예약표 (취소 · 노쇼 포함, 날짜 · 시작 순). from ~ to는 7일까지 */
    @Transactional(readOnly = true)
    public List<ReservationLine> lines(LocalDate from, LocalDate to, String serviceType, Long vaccineTypeId) {
        if (from == null || to == null || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_RANGE_DAYS) {
            throwIfAny(List.of(invalid("from")));
        }
        if (serviceType != null && !SERVICE_TYPES.contains(serviceType)) {
            throwIfAny(List.of(invalid("serviceType")));
        }
        List<ReservationRepository.Line> rows = reservations.lines(from, to, serviceType, vaccineTypeId);
        Map<Long, List<VaccineType>> types = reservations
                .vaccineTypes(rows.stream().map(ReservationRepository.Line::reservationId).toList()).stream()
                .collect(Collectors.groupingBy(ReservationRepository.VaccineTypeName::reservationId,
                        Collectors.mapping(v -> new VaccineType(v.vaccineTypeId(), v.name()), Collectors.toList())));
        return rows.stream()
                .map(r -> new ReservationLine(r.reservationId(), r.petId(), r.petName(), r.guardianName(),
                        r.phoneLast4(), r.serviceType(), types.getOrDefault(r.reservationId(), List.of()),
                        r.reservedOn(), HHMM.format(r.start()), HHMM.format(r.end()),
                        r.groomerStaffId() == null ? null : new Groomer(r.groomerStaffId(), r.groomerName()),
                        r.status(), r.memo(), r.fromContact()))
                .toList();
    }

    @Transactional(readOnly = true)
    public SettingsResponse settings() {
        ReservationSettings s = settingsReader.read();
        return new SettingsResponse(HHMM.format(s.openTime()), HHMM.format(s.closeTime()),
                s.closedDays().stream().sorted().map(day -> day.name().substring(0, 3)).toList(), s.vaccineMinutes(),
                s.groomMinutes(), s.vaccinePerSlot());
    }

    @Transactional(readOnly = true)
    public List<Groomer> groomers() {
        return reservations.activeGroomers().stream().map(g -> new Groomer(g.staffId(), g.name())).toList();
    }

    public static String hhmm(LocalTime t) {
        return HHMM.format(t);
    }

    /** 칸 검사 (만들기 · 고치기 공통). 다듬은 메모를 돌려준다 */
    private String checkFields(Draft d, String serviceType, List<ErrorResponse.FieldError> errors) {
        if (d.reservedOn() == null) {
            errors.add(new ErrorResponse.FieldError("reservedOn", ErrorCode.required("예약 날짜")));
        }
        if (d.startTime() == null) {
            errors.add(new ErrorResponse.FieldError("startTime", ErrorCode.required("예약 시간")));
        }
        List<Long> types = d.vaccineTypeIds() == null ? List.of() : d.vaccineTypeIds();
        if ("VACCINE".equals(serviceType)) {
            // 접종은 종류 1개 이상 · 담당 미용사 없음 (POL-RSV-008 · 014)
            if (types.isEmpty()) {
                errors.add(new ErrorResponse.FieldError("vaccineTypeIds", ErrorCode.required("접종 종류")));
            } else if (!reservations.allSelectableVaccineTypes(types)) {
                errors.add(invalid("vaccineTypeIds"));
            }
            if (d.groomerStaffId() != null) {
                errors.add(invalid("groomerStaffId"));
            }
        } else if ("GROOMING".equals(serviceType)) {
            if (!types.isEmpty()) {
                errors.add(invalid("vaccineTypeIds"));
            }
            if (d.groomerStaffId() != null && !reservations.isActiveGroomer(d.groomerStaffId())) {
                errors.add(invalid("groomerStaffId"));
            }
        }
        String memo = d.memo() == null || d.memo().isBlank() ? null : d.memo().strip();
        if (memo != null && memo.codePointCount(0, memo.length()) > MEMO_MAX) {
            errors.add(invalid("memo"));
        }
        return memo;
    }

    /**
     * 끝 시각을 정하고 영업시간 · 겹침을 본다. 그 날짜 '예약됨' 행을 잠근다. keptEnd가 있으면(날짜 · 시작 그대로인 고치기)
     * 그 끝 시각을 쓰고 영업시간 · 지난 시간은 보지 않는다 (이미 잡힌 예약, POL-RSV-006)
     */
    private LocalTime checkTime(String serviceType, String coatCode, long petId, LocalDate date, LocalTime start,
            Long groomer, Long exceptId, LocalTime keptEnd) {
        ReservationSettings s = settingsReader.read();
        LocalTime end = keptEnd != null ? keptEnd
                : start.plusMinutes(ReservationRules.durationMinutes(s, serviceType, coatCode));
        // 끝이 자정을 넘어 앞으로 돌면 영업시간 밖이다 (end > start 검사에 걸림)
        if (keptEnd == null && !ReservationRules.isBookable(s, date, start, end, clock.now())) {
            throw new ApiException(ErrorCode.RESERVATION_OUT_OF_HOURS);
        }
        List<ReservationRules.Booked> sameDay = lockSafe(() -> reservations.lockBookedOn(date));
        // 잠금을 기다리는 사이 시작 시각이 지났을 수 있어 최신 시각으로 다시 본다 (PR #459 CodeRabbit 리뷰, POL-RSV-021)
        if (keptEnd == null && !ReservationRules.isBookable(s, date, start, end, clock.now())) {
            throw new ApiException(ErrorCode.RESERVATION_OUT_OF_HOURS);
        }
        if (ReservationRules.duplicateForPet(sameDay, petId, serviceType, start, end, exceptId)
                || ReservationRules.conflicts(sameDay, serviceType, groomer, start, end, s.vaccinePerSlot(), exceptId)) {
            throw new ApiException(ErrorCode.RESERVATION_CONFLICT);
        }
        return end;
    }

    /**
     * 같은 날 동시 저장이 잠금에서 교착 · 시간 초과로 되돌려지면 500 대신 겹침으로 알린다 (PR #458 CodeRabbit 리뷰).
     * 되돌려진 쪽은 아무것도 저장되지 않았으므로 데스크가 다시 고르면 된다
     */
    private static <T> T lockSafe(java.util.function.Supplier<T> work) {
        try {
            return work.get();
        } catch (PessimisticLockingFailureException e) {
            throw new ApiException(ErrorCode.RESERVATION_CONFLICT);
        }
    }

    private void lockWrites() {
        lockSafe(() -> {
            reservations.lockReservationWrites();
            return null;
        });
    }

    private static Long groomerOf(Draft d) {
        return "GROOMING".equals(d.serviceType()) ? d.groomerStaffId() : null;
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
