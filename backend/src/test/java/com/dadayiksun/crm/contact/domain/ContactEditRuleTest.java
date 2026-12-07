package com.dadayiksun.crm.contact.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

/** 연락 기록 수정 가능 판단 (POL-DATA-006, #178). '오늘'은 한국 날짜로 넘어온다. */
class ContactEditRuleTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 25);

    @Test
    void 본인이_오늘_남긴_기록만() {
        assertThat(ContactEditRule.ownSameDay(3L, LocalDateTime.of(2026, 11, 25, 0, 0), 3L, TODAY)).isTrue();
        assertThat(ContactEditRule.ownSameDay(3L, LocalDateTime.of(2026, 11, 24, 23, 59), 3L, TODAY)).isFalse();
        assertThat(ContactEditRule.ownSameDay(5L, LocalDateTime.of(2026, 11, 25, 9, 0), 3L, TODAY)).isFalse();
    }

    @Test
    void 통화한_사람은_전화_기록만_다음_연락_예정일은_전화_안_받음_행만() {
        assertThat(ContactEditRule.talkedWithEditable(ContactMethod.PHONE)).isTrue();
        assertThat(ContactEditRule.talkedWithEditable(ContactMethod.SMS)).isFalse();
        assertThat(ContactEditRule.nextContactDateEditable("NO_ANSWER")).isTrue();
        assertThat(ContactEditRule.nextContactDateEditable("BOOKED")).isFalse();
        assertThat(ContactEditRule.nextContactDateEditable(null)).isFalse();
    }
}
