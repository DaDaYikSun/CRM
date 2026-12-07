package com.dadayiksun.crm.reservation.domain;

import java.time.LocalDate;
import java.util.List;

import com.dadayiksun.crm.visit.domain.ServiceType;

/**
 * '노쇼 표시됨' 이벤트 (API 설계 4-1, POL-RSV-010, #436). 노쇼 표시와 같은 트랜잭션에서 낸다.
 * contact가 듣고 그 아이 · 서비스(접종이면 예약한 종류)의 열린 주기를 다음 날 연락 대상으로 돌린다. reservation은 듣는 쪽을 모른다.
 * 예약 행은 JDBC로 써서 이벤트 전 flush가 필요 없다 (CONTRIBUTING 8-2 7번은 JPA 쓰기일 때).
 *
 * @param markedOn 노쇼로 표시한 날 (한국 날짜). 다음 연락일 = markedOn + 1
 * @param stillBooked 미용: 같은 아이에게 오늘 이후 '예약됨' 미용 예약이 따로 있음 → 다시 올리지 않는다 (PR #461 신아림 리뷰)
 * @param rebookedVaccineTypeIds 접종: 노쇼한 종류 중 같은 아이의 다른 '예약됨' 예약(오늘 이후)이 이미 가진 종류 → 그 종류만 그대로 둔다
 */
public record ReservationNoShowMarkedEvent(long reservationId, long petId, ServiceType serviceType,
        List<Long> vaccineTypeIds, LocalDate markedOn, boolean stillBooked, List<Long> rebookedVaccineTypeIds) {

    public ReservationNoShowMarkedEvent(long reservationId, long petId, ServiceType serviceType, List<Long> vaccineTypeIds,
            LocalDate markedOn) {
        this(reservationId, petId, serviceType, vaccineTypeIds, markedOn, false, List.of());
    }
}
