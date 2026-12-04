package com.dadayiksun.crm.dashboard.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.dashboard.domain.MetricsPeriod;
import com.dadayiksun.crm.dashboard.dto.MetricsResponse.Ratio;
import com.dadayiksun.crm.dashboard.dto.ReservationMetricsResponse;
import com.dadayiksun.crm.dashboard.repository.ReservationMetricsQuery;

/** S-02 예약 지표 (FR-RSV-007, 정책 2-10 [제안], API 설계 3-8). 세는 일은 SQL이 하고, 여기서는 기간 · 비율만 만든다. 기간 규칙은 재방문 지표와 같다 */
@Service
@Transactional(readOnly = true)
public class ReservationMetricsService {

    private final ReservationMetricsQuery query;
    private final KstClock clock;

    public ReservationMetricsService(ReservationMetricsQuery query, KstClock clock) {
        this.query = query;
        this.clock = clock;
    }

    public ReservationMetricsResponse metrics(String fromRaw, String toRaw) {
        MetricsPeriod period = MetricsPeriod.parse(fromRaw, toRaw, clock.today());
        ReservationMetricsQuery.Counts c = query.counts(period.from(), period.to());
        long total = c.total();
        return new ReservationMetricsResponse(period.from(), period.to(),
                Ratio.of(c.visited(), total), Ratio.of(c.noShow(), total), Ratio.of(c.sameDayCanceled(), total));
    }
}
