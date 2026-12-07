package com.dadayiksun.crm.reservation.domain;

import com.dadayiksun.crm.cycle.domain.ServiceType;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.reservation.domain.ReservationRules.Booked;

/** 예약 시간 규칙 (정책 2-10 POL-RSV-004~008 · 021). 기본값은 정책 6장 */
class ReservationRulesTest {

    private static final ReservationSettings S = new ReservationSettings(LocalTime.of(10, 0), LocalTime.of(19, 0),
            Set.of(DayOfWeek.SUNDAY), 30, Map.of("SHORT", 60, "MEDIUM", 60, "LONG", 120, "CURLY", 120), 2);
    /** 2026-12-03 (목) 09:00 */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 9, 0);
    private static final LocalDate THU = LocalDate.of(2026, 12, 3);

    private static LocalTime t(String hhmm) {
        return LocalTime.parse(hhmm);
    }

    @Test
    void 걸리는_시간은_접종_설정값_미용은_털_유형별() {
        assertThat(ReservationRules.durationMinutes(S, ServiceType.VACCINE, "LONG")).isEqualTo(30);
        assertThat(ReservationRules.durationMinutes(S, ServiceType.GROOMING, "MEDIUM")).isEqualTo(60);
        assertThat(ReservationRules.durationMinutes(S, ServiceType.GROOMING, "CURLY")).isEqualTo(120);
    }

    @Test
    void 영업시간_안의_30분_칸만_예약할_수_있다() {
        assertThat(ReservationRules.isBookable(S, THU, t("10:00"), t("10:30"), NOW)).isTrue();
        assertThat(ReservationRules.isBookable(S, THU, t("17:00"), t("19:00"), NOW)).isTrue(); // 끝이 닫는 시각
        assertThat(ReservationRules.isBookable(S, THU, t("10:15"), t("10:45"), NOW)).isFalse(); // 칸 시작 아님
        assertThat(ReservationRules.isBookable(S, THU, t("09:30"), t("10:00"), NOW)).isFalse(); // 열기 전
        assertThat(ReservationRules.isBookable(S, THU, t("17:30"), t("19:30"), NOW)).isFalse(); // 닫는 시각 넘음
    }

    @Test
    void 쉬는_요일_지난_시간_2개월_넘음은_안_된다() {
        assertThat(ReservationRules.isBookable(S, LocalDate.of(2026, 12, 6), t("10:00"), t("10:30"), NOW)).isFalse(); // 일요일
        assertThat(ReservationRules.isBookable(S, LocalDate.of(2026, 12, 2), t("10:00"), t("10:30"), NOW)).isFalse(); // 어제
        LocalDateTime noon = LocalDateTime.of(2026, 12, 3, 12, 0);
        assertThat(ReservationRules.isBookable(S, THU, t("12:00"), t("12:30"), noon)).isFalse(); // 오늘 지금 시각
        assertThat(ReservationRules.isBookable(S, THU, t("12:30"), t("13:00"), noon)).isTrue();
        assertThat(ReservationRules.isBookable(S, LocalDate.of(2027, 2, 3), t("10:00"), t("10:30"), NOW)).isTrue(); // 2개월 뒤 당일(수)
        assertThat(ReservationRules.isBookable(S, LocalDate.of(2027, 2, 4), t("10:00"), t("10:30"), NOW)).isFalse();
    }

    @Test
    void 미용은_같은_미용사와_겹치면_막고_미정은_세지_않는다() {
        List<Booked> day = List.of(new Booked(1, ServiceType.GROOMING, t("10:00"), t("12:00"), 5L),
                new Booked(2, ServiceType.GROOMING, t("10:00"), t("11:00"), null));
        assertThat(ReservationRules.conflicts(day, ServiceType.GROOMING, 5L, t("11:00"), t("12:00"), 2, null)).isTrue();
        assertThat(ReservationRules.conflicts(day, ServiceType.GROOMING, 5L, t("12:00"), t("13:00"), 2, null)).isFalse(); // 끝과 맞닿음
        assertThat(ReservationRules.conflicts(day, ServiceType.GROOMING, 6L, t("10:00"), t("11:00"), 2, null)).isFalse(); // 다른 미용사
        assertThat(ReservationRules.conflicts(day, ServiceType.GROOMING, null, t("10:00"), t("11:00"), 2, null)).isFalse(); // 미정
        assertThat(ReservationRules.conflicts(day, ServiceType.GROOMING, 5L, t("10:00"), t("12:00"), 2, 1L)).isFalse(); // 자기 자신
    }

    @Test
    void 접종은_한_칸에_설정한_수까지() {
        List<Booked> one = List.of(new Booked(1, ServiceType.VACCINE, t("10:00"), t("10:30"), null));
        assertThat(ReservationRules.conflicts(one, ServiceType.VACCINE, null, t("10:00"), t("10:30"), 2, null)).isFalse();
        List<Booked> two = List.of(one.get(0), new Booked(2, ServiceType.VACCINE, t("10:00"), t("10:30"), null));
        assertThat(ReservationRules.conflicts(two, ServiceType.VACCINE, null, t("10:00"), t("10:30"), 2, null)).isTrue();
        assertThat(ReservationRules.conflicts(two, ServiceType.VACCINE, null, t("10:30"), t("11:00"), 2, null)).isFalse();
    }

    @Test
    void 접종_정원은_칸마다_센다() {
        // 접종 60분 설정에서 10:00~10:30, 10:30~11:00이 있으면 새 10:00~11:00은 칸마다 2건 → 정원 2면 허용, 1이면 막힘 (PR #458 리뷰)
        List<Booked> split = List.of(new Booked(1, ServiceType.VACCINE, t("10:00"), t("10:30"), null),
                new Booked(2, ServiceType.VACCINE, t("10:30"), t("11:00"), null));
        assertThat(ReservationRules.conflicts(split, ServiceType.VACCINE, null, t("10:00"), t("11:00"), 2, null)).isFalse();
        assertThat(ReservationRules.conflicts(split, ServiceType.VACCINE, null, t("10:00"), t("11:00"), 1, null)).isTrue();
    }

    @Test
    void 같은_아이_같은_서비스는_시간이_겹칠_때만() {
        List<Booked> day = List.of(new Booked(1, ServiceType.GROOMING, t("10:00"), t("11:00"), null, 12L));
        assertThat(ReservationRules.duplicateForPet(day, 12L, ServiceType.GROOMING, t("10:30"), t("11:30"), null)).isTrue();
        assertThat(ReservationRules.duplicateForPet(day, 12L, ServiceType.GROOMING, t("11:00"), t("12:00"), null)).isFalse();
        assertThat(ReservationRules.duplicateForPet(day, 12L, ServiceType.VACCINE, t("10:00"), t("10:30"), null)).isFalse();
        assertThat(ReservationRules.duplicateForPet(day, 12L, ServiceType.GROOMING, t("10:00"), t("11:00"), 1L)).isFalse(); // 자기 자신
        assertThat(ReservationRules.duplicateForPet(day, 13L, ServiceType.GROOMING, t("10:00"), t("11:00"), null)).isFalse();
    }
}
