package com.dadayiksun.crm.visit.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class BroughtByPhoneTest {

    @Test
    void 뒤_4자리만_남긴다() {
        assertThat(BroughtByPhone.last4("01000001234")).isEqualTo("1234");
    }

    @Test
    void 네_자리_이하는_예외_없이_그대로() {
        assertThat(BroughtByPhone.last4("1234")).isEqualTo("1234");
        assertThat(BroughtByPhone.last4("12")).isEqualTo("12");
        assertThat(BroughtByPhone.last4("")).isEmpty();
    }
}
