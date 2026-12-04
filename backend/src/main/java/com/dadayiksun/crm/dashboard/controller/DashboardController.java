package com.dadayiksun.crm.dashboard.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.common.response.PageResponse;
import com.dadayiksun.crm.common.web.PageQuery;
import com.dadayiksun.crm.dashboard.dto.CustomerGroupsResponse;
import com.dadayiksun.crm.dashboard.dto.MetricsResponse;
import com.dadayiksun.crm.dashboard.dto.ReservationMetricsResponse;
import com.dadayiksun.crm.dashboard.dto.TrendResponse;
import com.dadayiksun.crm.dashboard.repository.WrongNumberQuery;
import com.dadayiksun.crm.dashboard.service.CustomerGroupService;
import com.dadayiksun.crm.dashboard.service.DashboardMetricsService;
import com.dadayiksun.crm.dashboard.service.DashboardTrendService;
import com.dadayiksun.crm.dashboard.service.ReservationMetricsService;
import com.dadayiksun.crm.dashboard.service.WrongNumberService;

/**
 * 대시보드 지표 (S-02, C15, API 설계 3-8). 관리자 · 데스크만: 역할 검사(#143)의 기본 규칙이 미용사를 403으로 막는다
 * (NFR-SEC-002, POL-ACC-011, T10 · T11).
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardMetricsService metrics;
    private final DashboardTrendService trends;
    private final WrongNumberService wrongNumbers;
    private final CustomerGroupService customerGroups;
    private final ReservationMetricsService reservationMetrics;

    public DashboardController(DashboardMetricsService metrics, DashboardTrendService trends,
                               WrongNumberService wrongNumbers, CustomerGroupService customerGroups,
                               ReservationMetricsService reservationMetrics) {
        this.metrics = metrics;
        this.trends = trends;
        this.wrongNumbers = wrongNumbers;
        this.customerGroups = customerGroups;
        this.reservationMetrics = reservationMetrics;
    }

    @GetMapping("/metrics")
    public ApiResponse<MetricsResponse> metrics(@RequestParam(required = false) String from,
                                                @RequestParam(required = false) String to) {
        return ApiResponse.of(metrics.metrics(from, to));
    }

    /** 재방문율 추이 · 예정일 대비 실제 방문 분포 (FR-DASH-007 · 008, #185). 기간 규칙은 metrics와 같다 */
    @GetMapping("/trends")
    public ApiResponse<TrendResponse> trends(@RequestParam(required = false) String from,
                                             @RequestParam(required = false) String to) {
        return ApiResponse.of(trends.trends(from, to));
    }

    /** ④ 번호 오류 보호자 모음 (FR-DASH-004, C22, #170) */
    @GetMapping("/wrong-numbers")
    public ApiResponse<PageResponse<WrongNumberQuery.Row>> wrongNumbers(@RequestParam(required = false) String page) {
        return ApiResponse.of(wrongNumbers.list(PageQuery.parse(page)));
    }

    /** 고객 그룹(단골 · 일반 · 휴면) 보호자 수와 누락 위험 아이 (FR-DASH-006, 정책 2-9, #332) */
    @GetMapping("/customer-groups")
    public ApiResponse<CustomerGroupsResponse> customerGroups() {
        return ApiResponse.of(customerGroups.get());
    }

    /** 예약 지표: 예약 → 방문 전환율 · 노쇼율 · 당일 취소율 (FR-RSV-007, 정책 2-10 [제안], #438). 기간 규칙은 metrics와 같다 */
    @GetMapping("/reservation-metrics")
    public ApiResponse<ReservationMetricsResponse> reservationMetrics(@RequestParam(required = false) String from,
                                                                      @RequestParam(required = false) String to) {
        return ApiResponse.of(reservationMetrics.metrics(from, to));
    }
}
