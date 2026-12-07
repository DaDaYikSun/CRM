package com.dadayiksun.crm.reservation.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.reservation.domain.ReservationRules.Booked;
import com.dadayiksun.crm.reservation.domain.ReservationStatus;

/**
 * 예약 묶음 대표의 저장소 (DB 설계 4-15 · 4-16, K16 ④ · K17). reservation · reservation_vaccine_type은 이것으로만 쓴다.
 * pet · guardian · staff · vaccine_type은 읽기만 한다 (주인이 저장한 값, K17 ②).
 */
public interface ReservationRepository {

    /** 예약할 아이: 보호자(복사용), 상태(무지개다리 확인), 털 유형 code(미용 걸리는 시간) */
    record PetInfo(long guardianId, PetStatus status, String coatCode) {
    }

    /** 아이 행을 잠가 읽는다: 예약 저장이 끝날 때까지 무지개다리 전환이 끼어들지 못한다 (PR #466 CodeRabbit 리뷰, POL-END-001) */
    Optional<PetInfo> pet(long petId);

    boolean isActiveGroomer(long staffId);

    /** 모두 있고 숨기지 않은 접종 종류인가 */
    boolean allSelectableVaccineTypes(Collection<Long> vaccineTypeIds);

    /** 예약 만들기 · 고치기를 한 줄로 세운다. 트랜잭션에서 다른 어떤 잠금보다 먼저 부른다 (DB 설계 4-16 아래) */
    void lockReservationWrites();

    /** 그 날짜의 '예약됨' 예약을 잠가 읽는다 (겹침 검사, DB 설계 4-16 아래). 트랜잭션 안에서만 부른다 */
    List<Booked> lockBookedOn(LocalDate date);

    record NewRow(long petId, long guardianId, String serviceType, LocalDate reservedOn, LocalTime start,
            LocalTime end, Long groomerStaffId, String memo, Long contactLogId, long staffId) {
    }

    long insert(NewRow row);

    /** 접종 종류를 지우고 다시 넣는다 (예약 행은 그대로, DB 설계 4-16) */
    void replaceVaccineTypes(long reservationId, Collection<Long> vaccineTypeIds);

    /** 고칠 · 취소할 예약 (잠가 읽음) */
    record Current(long reservationId, long petId, ServiceType serviceType, LocalDate reservedOn, LocalTime start,
            LocalTime end, Long groomerStaffId, ReservationStatus status) {
    }

    /** 같은 아이 · 서비스에 from 이후 '예약됨' 예약이 (exceptId 말고) 더 있는가 (노쇼 뒤 다시 올릴지, PR #461 리뷰) */
    boolean hasOtherBooked(long petId, ServiceType serviceType, LocalDate from, long exceptId);

    /** 같은 아이의 from 이후 '예약됨' 접종 예약(exceptId 말고)이 가진 접종 종류 (노쇼 뒤 종류마다 다시 올릴지) */
    java.util.Set<Long> bookedVaccineTypesFrom(long petId, LocalDate from, long exceptId);

    /** 잠그지 않고 예약의 아이만 읽는다 (아이는 바뀌지 않음). 아이 행을 예약 행보다 먼저 잠그려고 */
    Optional<Long> petIdOf(long reservationId);

    Optional<Current> lockById(long reservationId);

    void updateTime(long reservationId, LocalDate reservedOn, LocalTime start, LocalTime end, Long groomerStaffId,
            String memo, long staffId);

    void cancel(long reservationId, ReservationStatus status, LocalDateTime at, long staffId);

    /**
     * 무지개다리 → 그 아이의 남은(오늘 이후, at의 한국 날짜 포함) '예약됨' 예약을 취소 (POL-RSV-019, #633). 지난 날짜의 '예약됨'은
     * 데스크가 노쇼 · 방문으로 정리하게 둔다. 자동 취소라 canceled_by는 비우고, 오늘 예약도 'CANCELED'다 (보호자의 당일 취소가 아니라
     * 당일 취소율에 넣지 않음). 바꾼 행 수
     */
    int cancelBookedOfPet(long petId, LocalDateTime at);

    /** 미용사 비활성화 → 그 미용사의 남은(오늘 이후) '예약됨' 예약을 담당 미정으로 (POL-RSV-020, #633). 지난 기록은 그대로. 바꾼 행 수 */
    int unassignGroomer(long staffId, LocalDate today);

    /** 노쇼 표시 (POL-RSV-010, #436). 데스크가 직접 하고 자동으로 바꾸지 않는다 */
    void markNoShow(long reservationId, LocalDateTime at, long staffId);

    /** 그 보호자의 노쇼 예약 수. 예약을 만들 때 만든 시점의 보호자 칸(guardian_id)으로 센다 (POL-RSV-022, FR-RSV-012) */
    int noShowCount(long guardianId);

    /** 예약표 한 줄 (API 설계 3-11) */
    record Line(long reservationId, long petId, String petName, String guardianName, String phoneLast4,
            String serviceType, LocalDate reservedOn, LocalTime start, LocalTime end, Long groomerStaffId,
            String groomerName, String status, String memo, boolean fromContact) {
    }

    record VaccineTypeName(long reservationId, long vaccineTypeId, String name) {
    }

    /** from ~ to (양 끝 포함), 날짜 · 시작 시각 순. serviceType · vaccineTypeId가 null이면 거르지 않는다 */
    List<Line> lines(LocalDate from, LocalDate to, String serviceType, Long vaccineTypeId);

    List<VaccineTypeName> vaccineTypes(Collection<Long> reservationIds);

    record Groomer(long staffId, String name) {
    }

    /** 방문 → 방문함 (#435): 방문 값 (visit은 읽기만, K17 ②) */
    record VisitInfo(long petId, String serviceType, Long vaccineTypeId, LocalDate visitDate) {
    }

    Optional<VisitInfo> visit(long visitId);

    /**
     * 그 방문으로 끝낼 '예약됨' 예약 (잠가 읽음): 같은 아이 · 같은 서비스 · 같은 날. 접종이면 그 종류를 예약한 것만 (POL-RSV-012 · 016).
     * 여럿이면 시작이 이른 것
     */
    Optional<Long> lockBookedForVisit(long petId, String serviceType, Long vaccineTypeId, LocalDate date);

    void markVisited(long reservationId, long visitId);

    /** 활성 미용사, 이름순 */
    List<Groomer> activeGroomers();

    /** 전날 안내 문자 대상 한 건 (vaccineName: 접종 종류가 하나일 때만) */
    record ReminderTarget(long reservationId, String petName, ServiceType serviceType, LocalDate reservedOn,
            LocalTime start, String phone, String vaccineName) {
    }

    /** 그 날짜 '예약됨' · 아직 안 보냄 · createdBefore 이전(같은 시각 포함)에 만든 예약 · 수신 동의 보호자 · 활성 아이 (POL-RSV-017 · 019) */
    List<ReminderTarget> findReminderTargets(LocalDate reservedOn, LocalDateTime createdBefore);

    /** 보내기 직전에 잡는다: 아직 '예약됨'이고 안 보냈을 때만 표시하고 true (그 사이 취소됐거나 이미 보냈으면 false) */
    boolean markReminderSent(long reservationId, LocalDateTime at);

    /** 문자 발송이 실패하면 표시를 되돌린다 */
    void releaseReminder(long reservationId);}
