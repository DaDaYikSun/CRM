package com.dadayiksun.crm.view;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.common.response.ApiResponse;

/**
 * 계약 C19 {@code GET /api/reports/{petId}} (S-10, API 설계 3-9, FR-RPT-001 · 002).
 * 관리자 · 데스크만. 미용사는 RoleAccessRules 기본 규칙(목록에 없는 /api/** = 관리자 · 데스크)이 403으로 막는다
 * (POL-ACC-011 '리포트', API 설계 2장, T10). 연락 기록 요약이 들어가 '연락 기록 금지'와도 겹친다.
 * 여러 도메인을 합치므로 report가 아니라 조립 자리에 둔다 (API 설계 4-1, C4 Reader '리포트 조립 자리').
 */
@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ReportAssembler report;

    public ReportController(ReportAssembler report) {
        this.report = report;
    }

    @GetMapping("/{petId}")
    public ApiResponse<ReportAssembler.Response> report(@PathVariable("petId") Long petId) {
        return ApiResponse.of(report.assemble(petId));
    }
}
