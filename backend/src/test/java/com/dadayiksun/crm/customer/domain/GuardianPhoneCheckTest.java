package com.dadayiksun.crm.customer.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

/**
 * 번호 확인 배너 판단 (FR-CUS-006, POL-REG-008, API 설계 3-3 {@code phoneCheckNeeded}).
 * 경계: 마지막 확인일 + 1년 당일은 배너 없음, 그다음 날부터 배너 (#170 정책 담당 결정).
 */
class GuardianPhoneCheckTest {

    private static Guardian checkedAt(LocalDate day) {
        return Guardian.register("김보호", "01000000000", true, false, day, null);
    }

    @Test
    void 정확히_1년인_날은_배너가_없다() {
        Guardian g = checkedAt(LocalDate.of(2025, 11, 30));

        assertThat(g.phoneCheckNeeded(LocalDate.of(2026, 11, 30))).isFalse();
    }

    @Test
    void 확인일에서_1년하고_1일이_지나면_배너() {
        Guardian g = checkedAt(LocalDate.of(2025, 11, 30));

        assertThat(g.phoneCheckNeeded(LocalDate.of(2026, 12, 1))).isTrue();
    }

    @Test
    void 윤일에_확인했으면_다음_해_2월_28일이_1년이고_3월_1일부터_배너() {
        Guardian g = checkedAt(LocalDate.of(2024, 2, 29));

        assertThat(g.phoneCheckNeeded(LocalDate.of(2025, 2, 28))).isFalse();
        assertThat(g.phoneCheckNeeded(LocalDate.of(2025, 3, 1))).isTrue();
    }

    @Test
    void 번호_오류면_확인한_지_1년이_안_돼도_배너() {
        Guardian g = checkedAt(LocalDate.of(2026, 11, 1));
        g.markPhoneWrong();

        assertThat(g.phoneCheckNeeded(LocalDate.of(2026, 11, 30))).isTrue();
    }

    @Test
    void 확인함을_누르면_확인일이_오늘이고_상태는_OK라_배너가_사라진다() {
        Guardian g = checkedAt(LocalDate.of(2024, 1, 1));
        g.markPhoneWrong();

        g.confirmPhone(LocalDate.of(2026, 11, 30));

        assertThat(g.getPhoneCheckedAt()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(g.getPhoneStatus()).isEqualTo("OK");
        assertThat(g.getPhone()).isEqualTo("01000000000");
        assertThat(g.phoneCheckNeeded(LocalDate.of(2026, 11, 30))).isFalse();
    }
}
