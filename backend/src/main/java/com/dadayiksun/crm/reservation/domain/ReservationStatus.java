package com.dadayiksun.crm.reservation.domain;

/** reservation.status (DB 설계 4-16, POL-RSV-009): 예약됨 / 방문함 / 취소 / 당일 취소 / 노쇼. 응답 · DB 값은 이 이름 그대로 */
public enum ReservationStatus {
    BOOKED, VISITED, CANCELED, CANCELED_SAME_DAY, NO_SHOW
}
