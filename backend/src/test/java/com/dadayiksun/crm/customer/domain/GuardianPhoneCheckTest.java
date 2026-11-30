package com.dadayiksun.crm.customer.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

/** 번호 확인 배너 기준 (FR-CUS-006, POL-REG-008 고정값 1년): '지나면'이라 정확히 1년인 날은 아직 아니다 */
class GuardianPhoneCheckTest {

    private static final LocalDate CHECKED = LocalDate.of(2025, 11, 30);

    private static Guardian checkedOn(LocalDate date) {
        return Guardian.register("김보호", "01000000000", true, true, date, date.atStartOfDay());
    }

    @Test
    void 마지막_확인_후_1년이_지나면_배너_정확히_1년인_날은_아님() {
        Guardian g = checkedOn(CHECKED);

        assertThat(g.phoneCheckNeeded(LocalDate.of(2026, 11, 29))).isFalse();
        assertThat(g.phoneCheckNeeded(LocalDate.of(2026, 11, 30))).isFalse(); // 정확히 1년
        assertThat(g.phoneCheckNeeded(LocalDate.of(2026, 12, 1))).isTrue(); // 1년 + 1일
    }

    @Test
    void 번호_오류면_확인한_지_얼마_안_돼도_배너() {
        Guardian g = checkedOn(CHECKED);
        g.markPhoneWrong();

        assertThat(g.phoneCheckNeeded(CHECKED)).isTrue();
    }

    @Test
    void 확인함이면_번호는_그대로_확인_날짜는_오늘_번호_오류도_풀린다() {
        Guardian g = checkedOn(CHECKED);
        g.markPhoneWrong();
        LocalDate today = LocalDate.of(2026, 12, 5);

        g.confirmPhone(today);

        assertThat(g.getPhone()).isEqualTo("01000000000");
        assertThat(g.getPhoneCheckedAt()).isEqualTo(today);
        assertThat(g.getPhoneStatus()).isEqualTo("OK");
        assertThat(g.phoneCheckNeeded(today)).isFalse();
    }

    @Test
    void 윤년_2월_29일에_확인했으면_다음_해_2월_28일이_1년이고_3월_1일부터_배너() {
        Guardian g = Guardian.register("김보호", "01000000000", true, true, LocalDate.of(2028, 2, 29),
                LocalDateTime.of(2028, 2, 29, 9, 0));

        assertThat(g.phoneCheckNeeded(LocalDate.of(2029, 2, 28))).isFalse();
        assertThat(g.phoneCheckNeeded(LocalDate.of(2029, 3, 1))).isTrue();
    }
}
