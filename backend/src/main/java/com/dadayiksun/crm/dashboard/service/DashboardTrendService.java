package com.dadayiksun.crm.dashboard.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.dashboard.domain.MetricsPeriod;
import com.dadayiksun.crm.dashboard.dto.MetricsResponse.Ratio;
import com.dadayiksun.crm.dashboard.dto.TrendResponse.Buckets;
import com.dadayiksun.crm.dashboard.dto.TrendResponse;
import com.dadayiksun.crm.dashboard.repository.DashboardTrendQuery;
import com.dadayiksun.crm.visit.domain.ServiceType;

/**
 * S-02 재방문율 추이 · 예정일 대비 실제 방문 분포 (FR-DASH-007 · 008, #185).
 * 기간은 지표와 같은 규칙({@link MetricsPeriod}, #176). 추이는 한 주(월~일, 한국 날짜) 단위 (#185 결정). 목표선은 없다 (FR-DASH-007).
 */
@Service
@Transactional(readOnly = true)
public class DashboardTrendService {

    /**
     * 추이에 그릴 수 있는 주 수 상한. 아주 먼 과거를 고르면 주가 수만 개라 응답 · 그래프가 너무 커진다 (PR #257 리뷰).
     * 정책 숫자가 아니라 설계 상한이다. '1년 전 오늘 ~ 오늘'이 월~일 주로 54주까지 걸치므로 54주 (정책 7-3, #328 · #323).
     * 화면(frontend period.ts TREND_MAX_WEEKS)이 같은 값으로 먼저 막는다. 지표(metrics)는 합계 하나라 이 상한이 없다
     */
    static final int MAX_WEEKS = 54;

    private final DashboardTrendQuery query;
    private final KstClock clock;

    public DashboardTrendService(DashboardTrendQuery query, KstClock clock) {
        this.query = query;
        this.clock = clock;
    }

    public TrendResponse trends(String fromRaw, String toRaw) {
        MetricsPeriod period = MetricsPeriod.parse(fromRaw, toRaw, clock.today());
        if (ChronoUnit.WEEKS.between(monday(period.from()), monday(period.to())) + 1 > MAX_WEEKS) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, ErrorCode.VALIDATION_FALLBACK_MESSAGE,
                    List.of(new ErrorResponse.FieldError("from", ErrorCode.VALIDATION_FALLBACK_MESSAGE)));
        }
        Map<String, DashboardTrendQuery.WeeklyRevisit> byWeek = new HashMap<>();
        for (DashboardTrendQuery.WeeklyRevisit w : query.weeklyRevisit(period.from(), period.to())) {
            byWeek.put(w.weekStart() + "/" + w.serviceType(), w);
        }
        List<TrendResponse.Week> weeks = new ArrayList<>();
        for (LocalDate week = monday(period.from()); !week.isAfter(period.to()); week = week.plusWeeks(1)) {
            Ratio vaccineMiss = missRatio(byWeek.get(week + "/" + ServiceType.VACCINE.name()));
            Ratio groomingMiss = missRatio(byWeek.get(week + "/" + ServiceType.GROOMING.name()));
            weeks.add(new TrendResponse.Week(week, vaccineMiss.complement(), groomingMiss.complement(), vaccineMiss));
        }

        Buckets vaccine = Buckets.EMPTY;
        Buckets grooming = Buckets.EMPTY;
        for (DashboardTrendQuery.Distribution d : query.distribution(period.from(), period.to())) {
            Buckets b = new Buckets(d.early(), d.late0to7(), d.late8plus(), d.missed());
            ServiceType service = ServiceType.valueOf(d.serviceType());
            if (service == ServiceType.VACCINE) {
                vaccine = b;
            } else if (service == ServiceType.GROOMING) {
                grooming = b;
            }
        }
        return new TrendResponse(period.from(), period.to(), weeks, new TrendResponse.Distributions(vaccine, grooming));
    }

    static LocalDate monday(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /** 대상이 없는 주는 0/0이라 rate = null (POL-ERR-008) */
    private static Ratio missRatio(DashboardTrendQuery.WeeklyRevisit w) {
        return w == null ? Ratio.of(0, 0) : Ratio.of(w.missedPets(), w.pets());
    }
}
