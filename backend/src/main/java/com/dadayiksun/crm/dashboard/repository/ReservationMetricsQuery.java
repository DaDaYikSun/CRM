package com.dadayiksun.crm.dashboard.repository;

import java.time.LocalDate;

/**
 * S-02 예약 지표 조회 (FR-RSV-007, 정책 2-10 '예약 지표 계산 기준', #438). 다른 도메인 테이블(reservation, pet)을 읽기만 한다 (K17 ②).
 * 대상은 결과가 정해진 예약(방문함 · 노쇼 · 당일 취소)뿐이고, 무지개다리 아이의 예약은 모두 뺀다 (POL-END-002 · POL-MISS-008).
 */
public interface ReservationMetricsQuery {

    /** 예약 날짜({@code reserved_on})가 [from, to] 안인 예약의 결과별 수 */
    Counts counts(LocalDate from, LocalDate to);

    record Counts(long visited, long noShow, long sameDayCanceled) {
        /** 비율의 분모: 결과가 정해진 예약 수 */
        public long total() {
            return visited + noShow + sameDayCanceled;
        }
    }
}
