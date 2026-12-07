package com.dadayiksun.crm.reservation.domain;

import java.util.List;

import com.dadayiksun.crm.cycle.domain.ServiceType;

/**
 * 예약 탭에서 예약을 잡음 (연락 없이, #436 · PR #461 신아림 리뷰). 예약을 잡은 트랜잭션에서 낸다.
 * contact가 듣고 그 아이 · 서비스(접종이면 예약한 종류)의 열린 주기를 '예약함'으로 둔다: 연락 패널 '예약함'과 같게 연락 대상에서
 * 빠지고, 노쇼 뒤 다시 올라온 주기도 풀린다. 연락 패널에서 잡은 예약은 연락 저장이 이미 주기를 '예약함'으로 두므로 내지 않는다.
 * 예약 행은 JDBC로 써서 이벤트 전 flush가 필요 없다 (CONTRIBUTING 8-2 7번은 JPA 쓰기일 때).
 */
public record ReservationBookedEvent(long reservationId, long petId, ServiceType serviceType, List<Long> vaccineTypeIds) {
}
