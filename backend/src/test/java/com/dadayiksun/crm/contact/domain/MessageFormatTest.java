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

    // ---------------------------------------------------------------- 채운 문자 길이 (#321, DB 4-11 sms_body VARCHAR(1000))

    @Test
    void 가장_긴_값으로_채운_길이는_칸마다_컬럼_최대_글자_수로_센다() {
        // {예정일} 가장 긴 형식은 '9998년 12월 31일(지남)' 17자
        assertThat(MessageFormat.LONGEST_DUE_DATE).hasSize(17);
        // {아이 이름} 30 + ' ' + {예정일} 17
        assertThat(MessageFormat.longestFilledLength("VACCINE", "{아이 이름} {예정일}")).isEqualTo(48);
        // {병원 이름} 100 + {접종 종류} 50 + {병원 전화번호} 100 + {아이 이름} 30 + {예정일} 17
        String all = "{병원 이름}{접종 종류}{병원 전화번호}{아이 이름}{예정일}";
        assertThat(MessageFormat.longestFilledLength("VACCINE", all)).isEqualTo(297);
        // 미용 문구의 {접종 종류}는 빈 값
        assertThat(MessageFormat.longestFilledLength("GROOMING", all)).isEqualTo(247);
    }

    @Test
    void 채운_문자는_1000자까지_그대로_넘으면_1000자에서_자른다() {
        String exact = "가".repeat(1000);
        assertThat(MessageFormat.fitSmsBody(exact)).isSameAs(exact);
        assertThat(MessageFormat.fitSmsBody(exact + "나")).isEqualTo(exact);
        // 글자 수는 MySQL VARCHAR처럼 코드 포인트로 센다 (그림 문자를 반으로 자르지 않는다)
        String emoji = "🐶".repeat(1001);
        String cut = MessageFormat.fitSmsBody(emoji);
        assertThat(cut.codePointCount(0, cut.length())).isEqualTo(1000);
        assertThat(cut).isEqualTo("🐶".repeat(1000));
    }
}
