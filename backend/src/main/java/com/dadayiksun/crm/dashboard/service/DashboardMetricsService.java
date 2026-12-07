package com.dadayiksun.crm.dashboard.service;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.contact.domain.ContactMethod;
import com.dadayiksun.crm.contact.domain.ContactResult;
import com.dadayiksun.crm.dashboard.domain.MetricsPeriod;
import com.dadayiksun.crm.dashboard.dto.MetricsResponse;
import com.dadayiksun.crm.dashboard.repository.DashboardMetricsQuery;
import com.dadayiksun.crm.visit.domain.ServiceType;

/**
 * S-02 재방문 지표 · 연락 효과 지표 (FR-DASH-002 · 003, C15, API 설계 3-8, DB 설계 5-4).
 * 세는 일은 SQL이 하고(K16 ①), 여기서는 비율 · 빈 칸을 채운다. 결과 유형 5가지 · 연락 방법 2가지는 0건이어도 칸을 둔다.
 */
@Service
@Transactional(readOnly = true)
public class DashboardMetricsService {

    /** 결과 유형 5가지 (NFR-DATA-003, contact_log.result). 값 목록은 contact enum 한 곳 (#619) */
    static final List<String> RESULTS = Arrays.stream(ContactResult.values()).map(Enum::name).toList();
    /** 연락 방법 (contact_log.method) */
    static final List<String> METHODS = Arrays.stream(ContactMethod.values()).map(Enum::name).toList();

    private final DashboardMetricsQuery query;
    private final KstClock clock;

    public DashboardMetricsService(DashboardMetricsQuery query, KstClock clock) {
        this.query = query;
        this.clock = clock;
    }

    public MetricsResponse metrics(String fromRaw, String toRaw) {
        MetricsPeriod period = MetricsPeriod.parse(fromRaw, toRaw, clock.today());
        // 조회 글자는 받는 자리에서 한 번 enum으로
        Map<ServiceType, DashboardMetricsQuery.RevisitCount> revisit = byKey(query.revisit(period.from(), period.to()),
                r -> ServiceType.valueOf(r.serviceType()));
        Map<ServiceType, DashboardMetricsQuery.GapAverage> gap = byKey(query.gapAverage(period.from(), period.to()),
                g -> ServiceType.valueOf(g.serviceType()));

        DashboardMetricsQuery.RevisitCount vaccine = revisit.getOrDefault(ServiceType.VACCINE,
                new DashboardMetricsQuery.RevisitCount(ServiceType.VACCINE.name(), 0, 0));
        DashboardMetricsQuery.RevisitCount grooming = revisit.getOrDefault(ServiceType.GROOMING,
                new DashboardMetricsQuery.RevisitCount(ServiceType.GROOMING.name(), 0, 0));
        // 재방문 아이 = 대상 아이 − 누락 아이, 재방문율 = 1 − 누락률 (합이 늘 100%, POL-MISS-003)

        MetricsResponse.Ratio vaccineMiss = MetricsResponse.Ratio.of(vaccine.missedPets(), vaccine.pets());
        MetricsResponse.Ratio groomingMiss = MetricsResponse.Ratio.of(grooming.missedPets(), grooming.pets());
        return new MetricsResponse(period.from(), period.to(),
                new MetricsResponse.Revisit(vaccineMiss.complement(), groomingMiss.complement()),
                vaccineMiss,
                new MetricsResponse.GapDays(avg(gap.get(ServiceType.VACCINE)), avg(gap.get(ServiceType.GROOMING))),
                conversions(RESULTS, query.conversionByResult(period.from(), period.to())),
                conversions(METHODS, query.conversionByMethod(period.from(), period.to())));
    }

    /** 소수 첫째 자리까지 */
    private static Double avg(DashboardMetricsQuery.GapAverage g) {
        return g == null || g.avgGapDays() == null ? null : Math.round(g.avgGapDays() * 10.0) / 10.0;
    }

    private static Map<String, MetricsResponse.Conversion> conversions(List<String> keys,
                                                                       List<DashboardMetricsQuery.ConversionCount> rows) {
        Map<String, DashboardMetricsQuery.ConversionCount> byKey = byKey(rows, DashboardMetricsQuery.ConversionCount::key);
        Map<String, MetricsResponse.Conversion> out = new LinkedHashMap<>();
        for (String k : keys) {
            DashboardMetricsQuery.ConversionCount c = byKey.get(k);
            out.put(k, c == null ? MetricsResponse.Conversion.of(0, 0) : MetricsResponse.Conversion.of(c.converted(), c.total()));
        }
        return out;
    }

    private static <K, T> Map<K, T> byKey(List<T> rows, Function<T, K> key) {
        return rows.stream().collect(Collectors.toMap(key, Function.identity()));
    }
}
