package com.dadayiksun.crm.reservation.domain;

import java.util.List;

import com.dadayiksun.crm.visit.domain.ServiceType;

/**
 * '예약 취소됨' 이벤트 (POL-RSV-009, #634 류다연 결정). 취소 · 당일 취소와 같은 트랜잭션에서 낸다.
 * contact가 듣고 그 아이 · 서비스(접종이면 예약한 종류)의 열린 주기 중 '예약함'인 것을 '연락 전'으로 되돌린다.
 * reservation은 듣는 쪽을 모른다. 예약 행은 JDBC로 써서 이벤트 전 flush가 필요 없다 (CONTRIBUTING 8-2 7번은 JPA 쓰기일 때).
 *
 * @param stillBooked 미용: 같은 아이에게 오늘 이후 '예약됨' 미용 예약이 따로 있음 → 되돌리지 않는다
 * @param rebookedVaccineTypeIds 접종: 취소한 종류 중 같은 아이의 다른 '예약됨' 예약(오늘 이후)이 가진 종류 → 그 종류만 그대로 둔다
 */
public record ReservationCanceledEvent(long reservationId, long petId, ServiceType serviceType, List<Long> vaccineTypeIds,
        boolean stillBooked, List<Long> rebookedVaccineTypeIds) {
}
