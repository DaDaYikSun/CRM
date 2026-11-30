package com.dadayiksun.crm.contact.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** 같은 집 일괄 적용 규칙 (FR-CNT-006, POL-CNT-004, POL-TGT-003, POL-END-002). 오늘 = 2026-11-25. */
class HouseholdRuleTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 25);

    @Test
    void 항목_결과가_모두_같을_때만_같은_결과가_정해진다() {
        assertThat(HouseholdRule.sharedResult(List.of(ContactResult.BOOKED, ContactResult.BOOKED)))
                .contains(ContactResult.BOOKED);
        assertThat(HouseholdRule.sharedResult(List.of(ContactResult.BOOKED, ContactResult.REFUSED))).isEmpty();
        assertThat(HouseholdRule.sharedResult(Arrays.asList(ContactResult.BOOKED, null))).isEmpty();
        assertThat(HouseholdRule.sharedResult(List.of())).isEmpty();
    }

    @Test
    void 입력에_있는_아이_무지개다리_보류_중인_아이는_빠진다() {
        List<HouseholdRule.Schedule> household = List.of(
                new HouseholdRule.Schedule(101, 12, true, null),                      // 입력에 있는 아이
                new HouseholdRule.Schedule(201, 14, true, null),                      // 남김
                new HouseholdRule.Schedule(202, 15, false, null),                     // 무지개다리
                new HouseholdRule.Schedule(203, 16, true, TODAY),                     // 오늘까지 보류
                new HouseholdRule.Schedule(205, 18, true, TODAY.plusDays(20)),        // 보류 중
                new HouseholdRule.Schedule(204, 17, true, TODAY.minusDays(1)));       // 보류 끝남

        assertThat(HouseholdRule.extraSchedules(household, Set.of(12L), TODAY))
                .extracting(HouseholdRule.Schedule::scheduleId).containsExactly(201L, 204L);
    }
}
