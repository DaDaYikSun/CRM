package com.dadayiksun.crm.reservation.service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * 다른 도메인이 예약을 만들 때 부르는 주인 인터페이스 (API 설계 3-6 · 4-1, K17). 연락 '예약함'(contact, #434)이 연락 저장
 * 트랜잭션 안에서 부른다. 검사가 실패하면 ApiException을 던져 부른 쪽 저장도 되돌린다.
 */
public interface ReservationCommands {

    /** 예약 한 건 (아이 × 서비스). 접종이면 vaccineTypeIds 1개 이상, 미용이면 비움 (POL-RSV-014) */
    record Draft(long petId, String serviceType, List<Long> vaccineTypeIds, LocalDate reservedOn, LocalTime startTime,
            Long groomerStaffId, String memo) {
    }

    /** 만든 예약 id와 서버가 계산한 끝 시각 */
    record Created(long reservationId, LocalTime endTime) {
    }

    /** 연락 저장이 주기 행을 잠그기 전에 부른다: 예약 쓰기 잠금 → 아이 행 잠금 (잠금 순서, DB 설계 4-16 아래) */
    default void lockBeforeContact(java.util.Collection<Long> petIds) {
    }

    /** contactLogId는 '예약함' 연락 행 (예약 탭에서 만들면 null) */
    Created create(Draft draft, Long contactLogId, long staffId);
}
