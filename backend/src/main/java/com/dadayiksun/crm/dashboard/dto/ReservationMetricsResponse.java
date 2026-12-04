package com.dadayiksun.crm.dashboard.dto;

import java.time.LocalDate;

/**
 * S-02 예약 지표 (FR-RSV-007, 정책 2-10 [제안], API 설계 3-8). 비율마다 분자 · 분모를 함께 준다. 분모(결과가 정해진 예약)가 0이면 rate = null (POL-ERR-008).
 * 세 비율의 분모는 같고 분자의 합이 분모다.
 */
public record ReservationMetricsResponse(
        LocalDate from,
        LocalDate to,
        MetricsResponse.Ratio visitRate,
        MetricsResponse.Ratio noShowRate,
        MetricsResponse.Ratio sameDayCancelRate) {
}
