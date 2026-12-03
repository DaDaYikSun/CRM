package com.dadayiksun.crm.dashboard.service;

import java.time.LocalDate;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.dashboard.domain.CustomerGroupRules;
import com.dadayiksun.crm.dashboard.dto.CustomerGroupsResponse;
import com.dadayiksun.crm.dashboard.repository.CustomerGroupQuery;

/** S-02 고객 그룹 · 누락 위험 아이 (FR-DASH-006, 정책 2-9, API 설계 3-8). 기준은 {@link CustomerGroupRules}, 날짜는 한국 날짜. */
@Service
@Transactional(readOnly = true)
public class CustomerGroupService {

    private final CustomerGroupQuery query;
    private final KstClock clock;

    public CustomerGroupService(CustomerGroupQuery query, KstClock clock) {
        this.query = query;
        this.clock = clock;
    }

    public CustomerGroupsResponse get() {
        LocalDate today = clock.today();
        CustomerGroupQuery.Groups g = query.groups(CustomerGroupRules.loyalRecentFrom(today),
                CustomerGroupRules.windowFrom(today), CustomerGroupRules.LOYAL_MIN_VISITS);
        var items = query.atRisk(today, CustomerGroupRules.AT_RISK_LIST_LIMIT).stream()
                .map(r -> new CustomerGroupsResponse.Item(r.petId(), r.petName(), r.guardianName(), r.dueDate())).toList();
        return new CustomerGroupsResponse(new CustomerGroupsResponse.Groups(g.loyal(), g.regular(), g.dormant()),
                new CustomerGroupsResponse.AtRisk(query.atRiskCount(today), items));
    }
}
