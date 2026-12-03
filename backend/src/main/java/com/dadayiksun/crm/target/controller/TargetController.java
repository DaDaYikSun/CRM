package com.dadayiksun.crm.target.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.common.response.PageResponse;
import com.dadayiksun.crm.common.web.PageQuery;
import com.dadayiksun.crm.target.domain.TargetTab;
import com.dadayiksun.crm.target.dto.TargetLineResponse;
import com.dadayiksun.crm.target.dto.TargetSummaryResponse;
import com.dadayiksun.crm.target.service.TargetQueryService;

/**
 * 연락 대상 목록 (S-03, C11, API 설계 3-6). 관리자 · 데스크만 쓴다.
 * 미용사 403(NFR-SEC-002, POL-ACC-011)은 역할 검사(#143 RoleAccessFilter)의 기본 규칙이 막는다 (TargetAccessTest).
 */
@RestController
@RequestMapping("/api/targets")
public class TargetController {

    /** 고객관리 목록은 한 쪽에 10개 (2026-12-02 류다연 결정, #463) */
    static final int PAGE_SIZE = 10;

    private final TargetQueryService service;

    public TargetController(TargetQueryService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<PageResponse<TargetLineResponse>> list(@RequestParam(required = false) String tab,
                                                             @RequestParam(required = false) String page) {
        return ApiResponse.of(service.list(TargetTab.parse(tab), PageQuery.parse(page).withSize(PAGE_SIZE)));
    }

    @GetMapping("/summary")
    public ApiResponse<TargetSummaryResponse> summary() {
        return ApiResponse.of(service.summary());
    }
}
