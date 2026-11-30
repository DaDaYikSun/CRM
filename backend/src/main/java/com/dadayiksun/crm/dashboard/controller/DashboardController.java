package com.dadayiksun.crm.dashboard.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.common.response.PageResponse;
import com.dadayiksun.crm.common.web.PageQuery;
import com.dadayiksun.crm.dashboard.dto.MetricsResponse;
import com.dadayiksun.crm.dashboard.repository.WrongNumberQuery;
import com.dadayiksun.crm.dashboard.service.DashboardMetricsService;
import com.dadayiksun.crm.dashboard.service.WrongNumberService;

/**
 * 대시보드 지표 (S-02, C15, API 설계 3-8). 관리자 · 데스크만: 역할 검사(#143)의 기본 규칙이 미용사를 403으로 막는다
 * (NFR-SEC-002, POL-ACC-011, T10 · T11).
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardMetricsService metrics;
    private final WrongNumberService wrongNumbers;

    public DashboardController(DashboardMetricsService metrics, WrongNumberService wrongNumbers) {
        this.metrics = metrics;
        this.wrongNumbers = wrongNumbers;
    }

    @GetMapping("/metrics")
    public ApiResponse<MetricsResponse> metrics(@RequestParam(required = false) String from,
                                                @RequestParam(required = false) String to) {
        return ApiResponse.of(metrics.metrics(from, to));
    }

    /** ④ 번호 오류 보호자 모음 (FR-DASH-004, C22, #170) */
    @GetMapping("/wrong-numbers")
    public ApiResponse<PageResponse<WrongNumberQuery.Row>> wrongNumbers(@RequestParam(required = false) String page) {
        return ApiResponse.of(wrongNumbers.list(PageQuery.parse(page)));
    }
}
