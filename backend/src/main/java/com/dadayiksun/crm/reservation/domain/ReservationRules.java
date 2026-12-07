package com.dadayiksun.crm.reservation.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import com.dadayiksun.crm.visit.domain.ServiceType;

/**
 * 예약 시간 규칙 (정책 2-10). DB · 스프링 없이 테스트하는 순수 함수다. 날짜 · 시각은 한국 시간 (CLAUDE.md 7번).
 * 고정값(30분 칸 POL-RSV-005, 2개월 POL-RSV-021)은 여기 두고, 설정값은 {@link ReservationSettings}로 받는다.
 */
public final class ReservationRules {

    /** 시간표 한 칸 (POL-RSV-005, 고정값) */
    public static final int SLOT_MINUTES = 30;
    /** 시작 시각 + 이만큼 지나야 '확인 필요'이고 노쇼로 표시할 수 있다 (POL-RSV-010, 고정값) */
    public static final int NO_SHOW_CHECK_MINUTES = 30;
    /** 노쇼 표시한 날 + 이만큼 뒤에 다시 연락 대상 (POL-RSV-010, 고정값). 노쇼 응답 날짜와 contact가 저장하는 날짜가 함께 쓴다 */
    public static final int NO_SHOW_NEXT_CONTACT_DAYS = 1;
    /** 미래 예약은 오늘부터 이만큼 뒤까지 (POL-RSV-021, 고정값) */
    public static final int BOOKING_MONTHS = 2;

    private ReservationRules() {
    }

    /** 이미 잡힌 '예약됨' 예약 한 건 (겹침 검사용) */
    public record Booked(long reservationId, ServiceType serviceType, LocalTime start, LocalTime end, Long groomerStaffId,
            long petId) {

        /** 아이를 보지 않는 검사용 */
        public Booked(long reservationId, ServiceType serviceType, LocalTime start, LocalTime end, Long groomerStaffId) {
            this(reservationId, serviceType, start, end, groomerStaffId, 0L);
        }
    }

    /** 걸리는 시간(분): 접종은 설정값, 미용은 아이 털 유형의 설정값 (POL-RSV-006) */
    public static int durationMinutes(ReservationSettings s, ServiceType serviceType, String coatCode) {
        return serviceType == ServiceType.VACCINE ? s.vaccineMinutes() : s.groomMinutes().getOrDefault(coatCode, SLOT_MINUTES);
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
    public static boolean conflicts(List<Booked> sameDay, ServiceType serviceType, Long groomerStaffId, LocalTime start,
            LocalTime end, int vaccinePerSlot, Long exceptId) {
        List<Booked> overlapping = sameDay.stream()
                .filter(b -> exceptId == null || b.reservationId() != exceptId)
                .filter(b -> b.serviceType() == serviceType)
                .filter(b -> b.start().isBefore(end) && start.isBefore(b.end()))
                .toList();
        if (serviceType == ServiceType.VACCINE) {
            // 칸마다 그 칸을 차지한 접종 예약 수를 센다: 겹친 예약을 모두 더하면 서로 다른 칸에 있는 두 건도 한 칸으로 세게 된다
            // (PR #458 CodeRabbit 리뷰, POL-RSV-007 '한 칸에 2마리')
            for (LocalTime slot = start; slot.isBefore(end); slot = slot.plusMinutes(SLOT_MINUTES)) {
                LocalTime t = slot;
                long inSlot = overlapping.stream().filter(b -> !b.start().isAfter(t) && t.isBefore(b.end())).count();
                if (inSlot >= vaccinePerSlot) {
                    return true;
                }
                if (slot.plusMinutes(SLOT_MINUTES).isBefore(slot)) {
                    break; // 자정을 넘어 돌면 멈춘다
                }
            }
            return false;
        }
        return groomerStaffId != null && overlapping.stream().anyMatch(b -> groomerStaffId.equals(b.groomerStaffId()));
    }

    /**
     * 같은 아이의 같은 서비스 '예약됨'과 시간이 겹치는가. 한 아이가 같은 시간에 두 곳에 있을 수 없어 막는다
     * (요구사항 근거 없음(설계 결정)). 하루 한 건 제한은 정책에 없어 두지 않는다 (PR #458 · #455 CodeRabbit 리뷰).
     * 같은 날 여럿이면 방문은 시작이 가장 이른 예약 하나와 잇는다 (POL-RSV-012, #435)
     */
    public static boolean duplicateForPet(List<Booked> sameDay, long petId, ServiceType serviceType, LocalTime start,
            LocalTime end, Long exceptId) {
        return sameDay.stream().anyMatch(b -> b.petId() == petId && b.serviceType() == serviceType
                && (exceptId == null || b.reservationId() != exceptId)
                && b.start().isBefore(end) && start.isBefore(b.end()));
    }
}
