package com.dadayiksun.crm.dashboard.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.dashboard.domain.CustomerGroupRules;
import com.dadayiksun.crm.dashboard.repository.CustomerGroupQuery;

/** 고객 그룹 기준(정책 2-9)이 한국 날짜 기준으로 쿼리에 넘어가고 결과가 응답으로 옮겨지는지 (#332). */
class CustomerGroupServiceTest {

    @Test
    void 기준_날짜는_오늘에서_6개월_12개월_전이고_3번을_넘긴다() {
        CustomerGroupQuery query = mock(CustomerGroupQuery.class);
        KstClock clock = mock(KstClock.class);
        LocalDate today = LocalDate.of(2026, 12, 10);
        when(clock.today()).thenReturn(today);
        when(query.groups(LocalDate.of(2026, 6, 10), LocalDate.of(2025, 12, 10), 3))
                .thenReturn(new CustomerGroupQuery.Groups(2, 5, 7));
        when(query.atRiskCount(today)).thenReturn(25L);
        when(query.atRisk(today, CustomerGroupRules.AT_RISK_LIST_LIMIT)).thenReturn(
                List.of(new CustomerGroupQuery.AtRisk(9, "보리", "김보호", LocalDate.of(2026, 11, 1))));

        var res = new CustomerGroupService(query, clock).get();

        assertThat(res.groups().loyal()).isEqualTo(2);
        assertThat(res.groups().regular()).isEqualTo(5);
        assertThat(res.groups().dormant()).isEqualTo(7);
        assertThat(res.atRisk().total()).isEqualTo(25); // 목록은 AT_RISK_LIST_LIMIT(10)개까지, 전체 수는 따로 (#612)
        assertThat(res.atRisk().items()).hasSize(1);
        assertThat(res.atRisk().items().get(0).petName()).isEqualTo("보리");
        verify(query).groups(LocalDate.of(2026, 6, 10), LocalDate.of(2025, 12, 10), 3);
    }
}
