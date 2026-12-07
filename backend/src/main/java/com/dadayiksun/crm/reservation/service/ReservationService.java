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
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.reservation.domain.ReservationBookedEvent;
import com.dadayiksun.crm.reservation.domain.ReservationCanceledEvent;
import com.dadayiksun.crm.reservation.domain.ReservationNoShowMarkedEvent;
import com.dadayiksun.crm.reservation.domain.ReservationRules;
import com.dadayiksun.crm.reservation.domain.ReservationSettings;
import com.dadayiksun.crm.reservation.domain.ReservationStatus;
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
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void lockBeforeContact(java.util.Collection<Long> petIds) {
        lockWrites();
        petIds.stream().distinct().sorted().forEach(id -> lockSafe(() -> reservations.pet(id)));
    }

    @Override
    // READ COMMITTED: 잠금을 얻은 뒤의 읽기(설정 · 같은 날 예약)가 커밋된 최신 값을 본다. REPEATABLE READ면 잠금 전 첫 조회가
    // 스냅샷을 정해 관리자가 막 바꾼 정원 · 영업시간을 못 볼 수 있다 (PR #487 CodeRabbit 리뷰, ContactEditService #326와 같은 이유).
    // 겹침은 설정 행 잠금으로 줄을 세워 막으므로 간격 잠금에 기대지 않는다 (DB 설계 4-16 아래)
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Created create(Draft d, Long contactLogId, long staffId) {
        lockWrites(); // 다른 어떤 조회 · 잠금보다 먼저 (설정 → 아이 → 날짜 행)
        List<ErrorResponse.FieldError> errors = new ArrayList<>();
        ServiceType service = ServiceType.parse(d.serviceType()).orElse(null);
        if (d.serviceType() == null || d.serviceType().isBlank()) {
            errors.add(new ErrorResponse.FieldError("serviceType", ErrorCode.required("구분")));
        } else if (service == null) {
            errors.add(invalid("serviceType"));
        }
        String memo = checkFields(d, service, null, errors);
        throwIfAny(errors);

        // 아이 행 잠금 시간 초과도 500이 아니라 겹침으로 (PR #481 CodeRabbit 리뷰)
        ReservationRepository.PetInfo pet = lockSafe(() -> reservations.pet(d.petId()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (pet.status() == PetStatus.RAINBOW) {
            throw new ApiException(ErrorCode.PET_RAINBOW);
        }
        LocalTime end = checkTime(service, pet.coatCode(), d.petId(), d.reservedOn(), d.startTime(),
                groomerOf(service, d), null, null);
        long id = lockSafe(() -> reservations.insert(new ReservationRepository.NewRow(d.petId(), pet.guardianId(),
                service.name(), d.reservedOn(), d.startTime(), end, groomerOf(service, d), memo, contactLogId, staffId)));
        if (service == ServiceType.VACCINE) {
            reservations.replaceVaccineTypes(id, d.vaccineTypeIds());
        }
        if (contactLogId == null) {
            events.publishEvent(new ReservationBookedEvent(id, d.petId(), service,
                    service == ServiceType.VACCINE ? d.vaccineTypeIds() : List.of()));
        }
        return new Created(id, end);
    }

    /** 날짜 · 시각 · 담당 미용사 · 메모 · 접종 종류를 고친다. 아이 · 서비스는 바꾸지 않는다 (API 설계 3-11) */
    @Transactional(isolation = Isolation.READ_COMMITTED)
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
        if (cur.status() != ReservationStatus.BOOKED) {
            throw new ApiException(ErrorCode.RESERVATION_NOT_BOOKED);
        }
        List<ErrorResponse.FieldError> errors = new ArrayList<>();
        // 날짜 · 시작 시각까지 그대로일 때만 지금 담당의 활성 검사를 건너뛴다: 옮기면 비활성 미용사가 새 자리를 차지하지 않게 (PR #654 리뷰)
        boolean sameTime = java.util.Objects.equals(d.reservedOn(), cur.reservedOn()) && java.util.Objects.equals(d.startTime(), cur.start());
        String memo = checkFields(d, cur.serviceType(), sameTime ? cur.groomerStaffId() : null, errors);
        throwIfAny(errors);
        if (pet.status() == PetStatus.RAINBOW) {
            throw new ApiException(ErrorCode.PET_RAINBOW);
        }
        Draft fixed = new Draft(cur.petId(), cur.serviceType().name(), d.vaccineTypeIds(), d.reservedOn(), d.startTime(),
                d.groomerStaffId(), d.memo());
        // 날짜 · 시작 시각이 그대로면 저장된 끝 시각을 둔다: 메모 · 담당 미용사만 고쳐도 지금 설정으로 끝 시각이 바뀌지 않게
        // (POL-RSV-006, PR #458 CodeRabbit 리뷰). 담당 미용사까지 그대로면 차지한 자리가 안 바뀌어 겹침 · 정원도 다시 보지 않는다:
        // 정원을 줄인 뒤에도 이미 잡힌 예약의 메모 · 접종 종류는 고칠 수 있다 (POL-RSV-006, PR #466 CodeRabbit 리뷰)
        boolean samePlace = sameTime && java.util.Objects.equals(groomerOf(cur.serviceType(), fixed), cur.groomerStaffId());
        LocalTime end = samePlace ? cur.end()
                : checkTime(cur.serviceType(), pet.coatCode(), cur.petId(), d.reservedOn(), d.startTime(),
                        groomerOf(cur.serviceType(), fixed), reservationId, sameTime ? cur.end() : null);
        lockSafe(() -> {
            reservations.updateTime(reservationId, d.reservedOn(), d.startTime(), end, groomerOf(cur.serviceType(), fixed), memo, staffId);
            return null;
        });
        if (cur.serviceType() == ServiceType.VACCINE) {
            List<Long> before = reservations.vaccineTypes(List.of(reservationId)).stream()
                    .map(ReservationRepository.VaccineTypeName::vaccineTypeId).toList();
            reservations.replaceVaccineTypes(reservationId, d.vaccineTypeIds());
            // 새로 더한 종류의 주기도 '예약함'으로 (예약 탭 예약과 같게, PR #481 CodeRabbit 리뷰). 뺀 종류의 주기는 그대로 둔다:
            // 다른 예약 · 연락 결과로 '예약함'일 수 있어 되돌리면 안 된다. 그 주기는 누락 기준이 지나면 누락 탭으로 다시 온다
            List<Long> added = d.vaccineTypeIds().stream().filter(t -> !before.contains(t)).distinct().toList();
            if (!added.isEmpty()) {
                events.publishEvent(new ReservationBookedEvent(reservationId, cur.petId(), ServiceType.VACCINE, added));
            }
        }
        return end;
    }

    /**
     * 취소. 예약 날짜가 오늘(한국 날짜)이면 '당일 취소' (POL-RSV-009). '예약 취소됨'을 내면 contact가 '예약함'으로 빠져 있던 주기를
     * '연락 전'으로 되돌린다. 같은 서비스(접종이면 같은 종류)로 다른 '예약됨' 예약이 있으면 그대로 둔다 (#634 류다연 결정).
     * 잠금 · 격리는 노쇼와 같다: 아이 → 예약 행, READ COMMITTED
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String cancel(long reservationId, long staffId) {
        long petId = reservations.petIdOf(reservationId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        lockSafe(() -> reservations.pet(petId));
        ReservationRepository.Current cur = lockSafe(() -> reservations.lockById(reservationId))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (cur.status() != ReservationStatus.BOOKED) {
            throw new ApiException(ErrorCode.RESERVATION_NOT_BOOKED);
        }
        LocalDateTime now = clock.now();
        ReservationStatus status = cur.reservedOn().equals(now.toLocalDate())
                ? ReservationStatus.CANCELED_SAME_DAY : ReservationStatus.CANCELED;
        reservations.cancel(reservationId, status, now, staffId);
        StillBooked still = stillBooked(cur, now.toLocalDate());
        // 리스너가 주기 행을 잠그므로 교착 · 잠금 대기 초과도 다른 잠금처럼 409로 (PR #652 CodeRabbit 리뷰)
        publishLocked(new ReservationCanceledEvent(reservationId, cur.petId(), cur.serviceType(), still.types(),
                still.grooming(), still.vaccineTypes()));
        return status.name(); // 응답 글자 그대로
    }

    /**
     * 노쇼 · 취소한 예약의 접종 종류와, 같은 아이에게 오늘 이후 남은 다른 '예약됨' 예약 (그 주기는 '예약함' 그대로 둔다).
     * 접종 주기는 종류마다 따로라 종류마다 본다: A · B 중 B만 다른 예약에 있으면 A만 움직인다 (PR #461 · #465 · #466 리뷰)
     *
     * @param types 이 예약의 접종 종류 (미용이면 빈 목록)
     * @param grooming 미용: 다른 '예약됨' 미용 예약이 있음
     * @param vaccineTypes 접종: types 중 다른 '예약됨' 예약이 가진 종류
     */
    private record StillBooked(List<Long> types, boolean grooming, List<Long> vaccineTypes) {

        /** 움직일 주기가 남았나: 미용은 다른 예약이 없을 때, 접종은 다른 예약에 없는 종류가 있을 때 */
        boolean leavesAny(ServiceType serviceType) {
            return serviceType == ServiceType.GROOMING ? !grooming : vaccineTypes.size() < types.size();
        }
    }

    private StillBooked stillBooked(ReservationRepository.Current cur, LocalDate today) {
        long reservationId = cur.reservationId();
        if (cur.serviceType() == ServiceType.GROOMING) {
            return new StillBooked(List.of(), reservations.hasOtherBooked(cur.petId(), cur.serviceType(), today, reservationId),
                    List.of());
        }
        List<Long> types = reservations.vaccineTypes(List.of(reservationId)).stream()
                .map(ReservationRepository.VaccineTypeName::vaccineTypeId).toList();
        List<Long> rebooked = reservations.bookedVaccineTypesFrom(cur.petId(), today, reservationId).stream()
                .filter(types::contains).toList();
        return new StillBooked(types, false, rebooked);
    }

    /** 보호자의 노쇼 수 (POL-RSV-022). 읽기만 한다 */
    @Transactional(readOnly = true)
    public int noShowCount(long guardianId) {
        return reservations.noShowCount(guardianId);
    }

    /**
     * 노쇼 표시 (POL-RSV-010, FR-RSV-004, #436). '예약됨'이고 시작 + 30분이 지난 예약만('확인 필요'와 같은 경계, PR #461 리뷰).
     * '노쇼 표시됨'을 내면 contact가 열린 주기를 다음 날 연락 대상으로 돌린다. 실제로 다시 올리는 주기가 있을 때만 다음 연락일을,
     * 같은 서비스(접종이면 같은 종류)로 이미 다시 잡혀 아무것도 올리지 않으면 null을 돌려준다 (PR #461 · #481 리뷰).
     * READ COMMITTED: 아이 잠금을 기다린 뒤 다른 예약 · 접종 종류를 커밋된 최신 값으로 읽는다 (PR #461 · #465 · #466 리뷰)
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LocalDate markNoShow(long reservationId, long staffId) {
        // 아이 → 예약 행 순서로 잠근다: 같은 아이의 방문 기록(아이 → 주기 → 예약)과 같은 순서 (PR #458 · #460 신아림 리뷰)
        long petId = reservations.petIdOf(reservationId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        lockSafe(() -> reservations.pet(petId));
        ReservationRepository.Current cur = lockSafe(() -> reservations.lockById(reservationId))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (cur.status() != ReservationStatus.BOOKED) {
            throw new ApiException(ErrorCode.RESERVATION_NOT_BOOKED);
        }
        LocalDateTime now = clock.now();
        // 시작 + 30분이 지나야 노쇼다 ('확인 필요'와 같은 경계, POL-RSV-010). 날짜가 안 된 예약도 여기서 막힌다
        // (PR #461 신아림 · CodeRabbit 리뷰)
        if (now.isBefore(cur.reservedOn().atTime(cur.start()).plusMinutes(ReservationRules.NO_SHOW_CHECK_MINUTES))) {
            throwIfAny(List.of(new ErrorResponse.FieldError("startTime", NO_SHOW_TOO_EARLY)));
        }
        reservations.markNoShow(reservationId, now, staffId);
        LocalDate today = now.toLocalDate();
        StillBooked still = stillBooked(cur, today);
        publishLocked(new ReservationNoShowMarkedEvent(reservationId, cur.petId(), cur.serviceType(), still.types(),
                today, still.grooming(), still.vaccineTypes()));
        return still.leavesAny(cur.serviceType()) ? today.plusDays(ReservationRules.NO_SHOW_NEXT_CONTACT_DAYS) : null;
    }

    /** 예약표 (취소 · 노쇼 포함, 날짜 · 시작 순). from ~ to는 7일까지 */
    @Transactional(readOnly = true)
    public List<ReservationLine> lines(LocalDate from, LocalDate to, String serviceType, Long vaccineTypeId) {
        if (from == null || to == null || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_RANGE_DAYS) {
            throwIfAny(List.of(invalid("from")));
        }
        if (serviceType != null && ServiceType.parse(serviceType).isEmpty()) {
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

    /**
     * 칸 검사 (만들기 · 고치기 공통). 다듬은 메모를 돌려준다.
     * keptGroomer: 고치기에서 날짜 · 시작 시각이 그대로일 때의 지금 담당. 그대로 두면 활성인지 다시 보지 않는다
     * (비활성화 전에 잡힌 지난 예약도 메모는 고치게, #633). 옮기면 null이라 다시 본다 (PR #654 리뷰)
     */
    private String checkFields(Draft d, ServiceType serviceType, Long keptGroomer, List<ErrorResponse.FieldError> errors) {
        if (d.reservedOn() == null) {
            errors.add(new ErrorResponse.FieldError("reservedOn", ErrorCode.required("예약 날짜")));
        }
        if (d.startTime() == null) {
            errors.add(new ErrorResponse.FieldError("startTime", ErrorCode.required("예약 시간")));
        }
        List<Long> types = d.vaccineTypeIds() == null ? List.of() : d.vaccineTypeIds();
        if (serviceType == ServiceType.VACCINE) {
            // 접종은 종류 1개 이상 · 담당 미용사 없음 (POL-RSV-008 · 014)
            if (types.isEmpty()) {
                errors.add(new ErrorResponse.FieldError("vaccineTypeIds", ErrorCode.required("접종 종류")));
            } else if (!reservations.allSelectableVaccineTypes(types)) {
                errors.add(invalid("vaccineTypeIds"));
            }
            if (d.groomerStaffId() != null) {
                errors.add(invalid("groomerStaffId"));
            }
        } else if (serviceType == ServiceType.GROOMING) {
            if (!types.isEmpty()) {
                errors.add(invalid("vaccineTypeIds"));
            }
            if (d.groomerStaffId() != null && !d.groomerStaffId().equals(keptGroomer)
                    && !reservations.isActiveGroomer(d.groomerStaffId())) {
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
    private LocalTime checkTime(ServiceType serviceType, String coatCode, long petId, LocalDate date, LocalTime start,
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

    /** 주기 행을 잠그는 리스너가 듣는 이벤트. 잠금 예외는 RESERVATION_CONFLICT로 (트랜잭션 전체가 되돌아간다) */
    private void publishLocked(Object event) {
        lockSafe(() -> {
            events.publishEvent(event);
            return null;
        });
    }

    private void lockWrites() {
        lockSafe(() -> {
            reservations.lockReservationWrites();
            return null;
        });
    }

    private static Long groomerOf(ServiceType serviceType, Draft d) {
        return serviceType == ServiceType.GROOMING ? d.groomerStaffId() : null;
    }

    /** 정책 4-2 '노쇼를 너무 일찍 표시' (POL-RSV-010, #493 · #507). 30분은 고정값 상수에서 */
    static final String NO_SHOW_TOO_EARLY =
            "예약 시작 " + ReservationRules.NO_SHOW_CHECK_MINUTES + "분이 지나야 노쇼로 표시할 수 있습니다.";

    private static ErrorResponse.FieldError invalid(String field) {
        return new ErrorResponse.FieldError(field, ErrorCode.VALIDATION_FALLBACK_MESSAGE);
    }

    private static void throwIfAny(List<ErrorResponse.FieldError> errors) {
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors.get(0).message(), List.copyOf(errors));
        }
    }
}
