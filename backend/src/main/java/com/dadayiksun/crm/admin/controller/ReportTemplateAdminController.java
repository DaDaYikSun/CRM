package com.dadayiksun.crm.admin.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.auth.access.AdminOnly;
import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.report.dto.ReportTemplateForm;
import com.dadayiksun.crm.report.service.ReportTemplateService;

/**
 * B-05 리포트 양식 (FR-ADM-009, 계약 C19, API 설계 3-10, #181). 관리자만 (POL-ACC-002, NFR-SEC-002):
 * {@code /api/admin/**} 경로 규칙(RoleAccessRules)과 {@link AdminOnly}가 막는다.
 * 화면용 Controller만 둔다. 값 검사 · 저장 · 변경 이력은 양식 주인 report가 한다 (R4).
 */
@RestController
@AdminOnly
@RequestMapping("/api/admin/report-template")
public class ReportTemplateAdminController {

    private final ReportTemplateService templates;

    public ReportTemplateAdminController(ReportTemplateService templates) {
        this.templates = templates;
    }

    @GetMapping
    public ApiResponse<ReportTemplateForm> get() {
        return ApiResponse.of(templates.get());
    }

    @PutMapping
    public ApiResponse<ReportTemplateForm> save(@RequestBody ReportTemplateForm body) {
        return ApiResponse.of(templates.save(body));
    }
}
