package com.dadayiksun.crm.reservation.domain;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Map;
import java.util.Set;

/**
 * 예약 설정값 (setting 'RESERVATION_*' 9행, DB 설계 4-8, POL-RSV-004 · 006 · 007).
 *
 * @param groomMinutes 털 유형 code(SHORT · MEDIUM · LONG · CURLY)별 미용 걸리는 시간(분)
 */
public record ReservationSettings(LocalTime openTime, LocalTime closeTime, Set<DayOfWeek> closedDays,
        int vaccineMinutes, Map<String, Integer> groomMinutes, int vaccinePerSlot) {
}
