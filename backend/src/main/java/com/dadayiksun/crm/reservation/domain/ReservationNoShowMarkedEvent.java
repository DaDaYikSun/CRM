package com.dadayiksun.crm.reservation.domain;

import java.time.LocalDate;
import java.util.List;

/**
 * '노쇼 표시됨' 이벤트 (API 설계 4-1, POL-RSV-010, #436). 노쇼 표시와 같은 트랜잭션에서 낸다.
 * contact가 듣고 그 아이 · 서비스(접종이면 예약한 종류)의 열린 주기를 다음 날 연락 대상으로 돌린다. reservation은 듣는 쪽을 모른다.
 * 예약 행은 JDBC로 써서 이벤트 전 flush가 필요 없다 (CONTRIBUTING 8-2 7번은 JPA 쓰기일 때).
 *
 * @param markedOn 노쇼로 표시한 날 (한국 날짜). 다음 연락일 = markedOn + 1
 * @param stillBooked 같은 아이 · 서비스에 오늘 이후 '예약됨' 예약이 따로 있음: 이미 다시 잡혔으니 다시 연락 대상으로 올리지 않는다
 *                    (PR #461 신아림 리뷰)
 */
public record ReservationNoShowMarkedEvent(long reservationId, long petId, String serviceType,
        List<Long> vaccineTypeIds, LocalDate markedOn, boolean stillBooked) {

    public ReservationNoShowMarkedEvent(long reservationId, long petId, String serviceType, List<Long> vaccineTypeIds,
            LocalDate markedOn) {
        this(reservationId, petId, serviceType, vaccineTypeIds, markedOn, false);
    }
}
