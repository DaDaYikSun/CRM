package com.dadayiksun.crm.cycle.domain;

import static com.dadayiksun.crm.cycle.domain.VaccinePhase.BOOSTER;
import static com.dadayiksun.crm.cycle.domain.VaccinePhase.PREVENTIVE;
import static com.dadayiksun.crm.cycle.domain.VaccinePhase.PRIMARY;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

class VaccineProgressTest {

    static final LocalDate BIRTH = LocalDate.of(2026, 6, 1);
    // 종합백신: 기초 5회 · 생후 16주(112일) 이후 1건이면 기초 끝 (DB 설계 4-7)
    static final List<VaccineRule> DHPPL = List.of(
            new VaccineRule(PRIMARY, 42, 365, 14, 5, 112),
            new VaccineRule(BOOSTER, 365, null, 365, null));
    static final List<VaccineRule> HEARTWORM = List.of(new VaccineRule(PREVENTIVE, 56, null, 30, null));

    @Test
    void 기초가_남으면_몇_회_중_몇_회() {
        var p = VaccineProgress.of(BIRTH, DHPPL, List.of(BIRTH.plusDays(42), BIRTH.plusDays(56)), 2026);
        assertThat(p).isEqualTo(new VaccineProgress(5, 2, 2));
    }

    @Test
    void 기초를_다_채우거나_16주_뒤_기록이_있으면_기초_표시_없이_올해_횟수() {
        var five = List.of(42, 56, 70, 84, 98).stream().map(BIRTH::plusDays).toList();
        assertThat(VaccineProgress.of(BIRTH, DHPPL, five, 2026)).isEqualTo(new VaccineProgress(null, null, 5));
        // 생후 16주 뒤 첫 기록 1건 → 기초 끝 (#266)
        assertThat(VaccineProgress.of(BIRTH, DHPPL, List.of(BIRTH.plusDays(120)), 2026))
                .isEqualTo(new VaccineProgress(null, null, 1));
    }

    @Test
    void 기초_행이_없는_종류는_올해_횟수만() {
        var doses = List.of(LocalDate.of(2025, 12, 1), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1));
        assertThat(VaccineProgress.of(BIRTH.minusYears(3), HEARTWORM, doses, 2026))
                .isEqualTo(new VaccineProgress(null, null, 2));
    }

    @Test
    void 기록이_없으면_기초_0회() {
        assertThat(VaccineProgress.of(BIRTH, DHPPL, List.of(), 2026)).isEqualTo(new VaccineProgress(5, 0, 0));
    }
}
