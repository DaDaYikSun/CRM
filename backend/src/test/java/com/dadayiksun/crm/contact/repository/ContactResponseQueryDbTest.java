package com.dadayiksun.crm.contact.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.support.RealDbTest;

/** 응답 패턴 집계 SQL (FR-CUS-011, 정책 2-5 [제안]): 묶음 단위, 받음 먼저, 번호 오류 · 문자 제외. */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class ContactResponseQueryDbTest extends RealDbTest {

    @Autowired
    private ContactResponseQuery query;

    private static final LocalDateTime AT = LocalDate.of(2026, 12, 1).atTime(10, 0);

    @Test
    void 묶음을_한_번으로_세고_번호_오류만인_묶음과_문자는_뺀다() {
        long desk = staff("데스크가");
        long guardian = guardian(desk, "OK");
        long pet = pet(guardian, "보리", desk);
        long schedule = groomingSchedule(pet, LocalDate.of(2026, 12, 1));

        phoneContact(schedule, "NO_ANSWER", AT, desk); // 안 받음
        phoneContact(schedule, "BOOKED", AT, desk); // 받음
        phoneContact(schedule, "WRONG_NUMBER", AT, desk); // 센 연락에서 뺀다
        long noAnswer = phoneContact(schedule, "NO_ANSWER", AT, desk); // 한 묶음: 안 받음 + 거절 → 받음, 한 번
        long refused = phoneContact(schedule, "REFUSED", AT, desk);
        jdbc.update("UPDATE contact_log SET contact_group_id = (SELECT contact_group_id FROM (SELECT contact_group_id "
                + "FROM contact_log WHERE contact_log_id = ?) x) WHERE contact_log_id = ?", noAnswer, refused);
        mockSms(schedule, AT, desk); // 문자는 세지 않는다

        var counts = query.counts(guardian);

        assertThat(counts.called()).isEqualTo(3);
        assertThat(counts.answered()).isEqualTo(2);
    }

    @Test
    void 안_받음과_번호_오류가_섞인_묶음은_받음으로_센다() {
        // 정책 2-5 6번 '받음 먼저' [제안, 류다연 결정 2026-12-04]
        long desk = staff("데스크다");
        long guardian = guardian(desk, "OK");
        long schedule = groomingSchedule(pet(guardian, "콩이", desk), LocalDate.of(2026, 12, 1));

        long noAnswer = phoneContact(schedule, "NO_ANSWER", AT, desk);
        long wrong = phoneContact(schedule, "WRONG_NUMBER", AT, desk);
        jdbc.update("UPDATE contact_log SET contact_group_id = (SELECT contact_group_id FROM (SELECT contact_group_id "
                + "FROM contact_log WHERE contact_log_id = ?) x) WHERE contact_log_id = ?", noAnswer, wrong);

        var counts = query.counts(guardian);

        assertThat(counts.called()).isEqualTo(1);
        assertThat(counts.answered()).isEqualTo(1);
    }

    @Test
    void 연락이_없으면_0_0() {
        long desk = staff("데스크나");
        var counts = query.counts(guardian(desk, "OK"));

        assertThat(counts.called()).isZero();
        assertThat(counts.answered()).isZero();
    }
}
