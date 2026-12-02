package com.dadayiksun.crm.reservation.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 예약 시간 규칙 (정책 2-10). DB · 스프링 없이 테스트하는 순수 함수다. 날짜 · 시각은 한국 시간 (CLAUDE.md 7번).
 * 고정값(30분 칸 POL-RSV-005, 2개월 POL-RSV-021)은 여기 두고, 설정값은 {@link ReservationSettings}로 받는다.
 */
public final class ReservationRules {

    /** 시간표 한 칸 (POL-RSV-005, 고정값) */
    public static final int SLOT_MINUTES = 30;
    /** 미래 예약은 오늘부터 이만큼 뒤까지 (POL-RSV-021, 고정값) */
    public static final int BOOKING_MONTHS = 2;

    private ReservationRules() {
    }

    /** 이미 잡힌 '예약됨' 예약 한 건 (겹침 검사용) */
    public record Booked(long reservationId, String serviceType, LocalTime start, LocalTime end, Long groomerStaffId) {
    }

    /** 걸리는 시간(분): 접종은 설정값, 미용은 아이 털 유형의 설정값 (POL-RSV-006) */
    public static int durationMinutes(ReservationSettings s, String serviceType, String coatCode) {
        return "VACCINE".equals(serviceType) ? s.vaccineMinutes() : s.groomMinutes().getOrDefault(coatCode, SLOT_MINUTES);
    }

    /** 30분 칸 시작인지 (POL-RSV-005) */
    public static boolean isSlotStart(LocalTime t) {
        return t.getMinute() % SLOT_MINUTES == 0 && t.getSecond() == 0 && t.getNano() == 0;
    }

    /**
     * 예약할 수 있는 날짜 · 시각인가 (POL-RSV-004 · 005 · 021): 30분 칸 시작, 영업시간 안(끝 시각 포함), 쉬는 요일 아님,
     * 오늘 ~ 오늘 + 2개월, 오늘이면 지금보다 늦게 시작.
     */
    public static boolean isBookable(ReservationSettings s, LocalDate date, LocalTime start, LocalTime end,
            LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        return isSlotStart(start)
                && end.isAfter(start)
                && !start.isBefore(s.openTime())
                && !end.isAfter(s.closeTime())
                && !s.closedDays().contains(date.getDayOfWeek())
                && !date.isBefore(today)
                && !date.isAfter(today.plusMonths(BOOKING_MONTHS))
                && (!date.equals(today) || start.isAfter(now.toLocalTime()));
    }

    /**
     * 겹치는가 (POL-RSV-007 · 008). 미용은 같은 담당 미용사의 미용 예약과 시간이 겹치면(미정은 세지 않음),
     * 접종은 시간이 겹치는 접종 예약이 한 칸 수 이상이면. exceptId는 고치는 예약 자신 (없으면 null).
     */
    public static boolean conflicts(List<Booked> sameDay, String serviceType, Long groomerStaffId, LocalTime start,
            LocalTime end, int vaccinePerSlot, Long exceptId) {
        List<Booked> overlapping = sameDay.stream()
                .filter(b -> exceptId == null || b.reservationId() != exceptId)
                .filter(b -> b.serviceType().equals(serviceType))
                .filter(b -> b.start().isBefore(end) && start.isBefore(b.end()))
                .toList();
        if ("VACCINE".equals(serviceType)) {
            return overlapping.size() >= vaccinePerSlot;
        }
        return groomerStaffId != null && overlapping.stream().anyMatch(b -> groomerStaffId.equals(b.groomerStaffId()));
    }
}
