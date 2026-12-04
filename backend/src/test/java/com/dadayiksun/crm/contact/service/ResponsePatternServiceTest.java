package com.dadayiksun.crm.contact.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.contact.repository.ContactResponseQuery.Counts;

class ResponsePatternServiceTest {

    private static ResponsePatternService with(long called, long answered) {
        return new ResponsePatternService(id -> new Counts(called, answered));
    }

    @Test
    void 센_연락이_3번_미만이면_주지_않는다() {
        assertThat(with(2, 1).pattern(1L)).isNull();
        assertThat(with(0, 0).pattern(1L)).isNull();
    }

    @Test
    void 센_연락이_3번_이상이면_전화_N번_중_M번() {
        assertThat(with(3, 0).pattern(1L)).isEqualTo(new ResponsePatternService.ResponsePattern(3, 0));
        assertThat(with(5, 1).pattern(1L)).isEqualTo(new ResponsePatternService.ResponsePattern(5, 1));
    }
}
