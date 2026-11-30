package com.dadayiksun.crm.contact.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

/** 문자 문구 칸 채우기 (계약 C18, 정책 4-3 {예정일} · {병원 전화번호} 형식 · '(지남)', POL-CNT-005, #227) */
class MessageFormatTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 25);

    @Test
    void 예정일은_월_일로_쓰고_올해가_아니면_연도를_붙이고_지났으면_지남() {
        assertThat(MessageFormat.dueDate(LocalDate.of(2026, 11, 25), TODAY)).isEqualTo("11월 25일");
        assertThat(MessageFormat.dueDate(LocalDate.of(2026, 12, 3), TODAY)).isEqualTo("12월 3일");
        assertThat(MessageFormat.dueDate(LocalDate.of(2027, 1, 5), TODAY)).isEqualTo("2027년 1월 5일");
        assertThat(MessageFormat.dueDate(LocalDate.of(2026, 8, 3), TODAY)).isEqualTo("8월 3일(지남)");
        assertThat(MessageFormat.dueDate(LocalDate.of(2025, 12, 31), TODAY)).isEqualTo("2025년 12월 31일(지남)");
    }

    @Test
    void 병원_전화번호는_하이픈_형식이고_규칙에_안_맞으면_그대로() {
        assertThat(MessageFormat.hospitalPhone("020000000")).isEqualTo("02-000-0000");
        assertThat(MessageFormat.hospitalPhone("0200000000")).isEqualTo("02-0000-0000");
        assertThat(MessageFormat.hospitalPhone("0310000000")).isEqualTo("031-000-0000");
        assertThat(MessageFormat.hospitalPhone("01000000000")).isEqualTo("010-0000-0000");
        assertThat(MessageFormat.hospitalPhone("15880000")).isEqualTo("1588-0000");
        assertThat(MessageFormat.hospitalPhone("123")).isEqualTo("123");
        assertThat(MessageFormat.hospitalPhone("050500000000")).isEqualTo("050500000000");
    }

    @Test
    void 아이_이름과_예정일이_모두_있어야_저장할_수_있다() {
        assertThat(MessageFormat.hasRequiredPlaceholders("{아이 이름} {예정일}")).isTrue();
        assertThat(MessageFormat.hasRequiredPlaceholders("{아이 이름}의 접종")).isFalse();
        assertThat(MessageFormat.hasRequiredPlaceholders("{예정일}에 오세요")).isFalse();
        assertThat(MessageFormat.hasRequiredPlaceholders(null)).isFalse();
    }

    @Test
    void 칸을_채우고_값_안의_글자는_다시_바꾸지_않는다() {
        MessageFormat.Values v = new MessageFormat.Values("{아이 이름} 병원", "보리", null, "11월 14일", "02-000-0000");

        assertThat(MessageFormat.fill("[{병원 이름}] {아이 이름}의 {접종 종류} {예정일} {병원 전화번호} {모르는 칸}", v))
                .isEqualTo("[{아이 이름} 병원] 보리의  11월 14일 02-000-0000 {모르는 칸}");
    }
}
