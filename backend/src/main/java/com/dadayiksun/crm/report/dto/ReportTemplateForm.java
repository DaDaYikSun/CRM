package com.dadayiksun.crm.report.dto;

import java.util.Map;

import com.dadayiksun.crm.report.domain.ReportTemplate;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * {@code GET} · {@code PUT /api/admin/report-template}의 입출력 (계약 C19, API 설계 3-10 '리포트 양식', FR-ADM-009).
 * 아이별 진료 내용 칸은 없다. 병원 공통 안내(careNote)만 받는다 (POL-RPT-002, #413). 요청에 모르는 칸이 오면 {@code unknown}에 모아 서비스가 거부한다
 * (진료 내용 같은 항목을 몰래 담지 못하게). 출력에서는 비어 있어 나오지 않는다.
 *
 * @param historyMonths 지난 이력 기간(개월). null이면 전체 (DB 4-13)
 * @param footerNote    아래 안내 문구. null이면 없음
 * @param careNote      병원 공통 진료 · 상담 · 홈케어 안내. null이면 없음 (#413)
 */
public record ReportTemplateForm(String title, Sections sections, Integer historyMonths, String footerNote,
        String careNote,
        @JsonAnySetter @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Object> unknown) {

    /** 담을 항목 4가지 (POL-RPT-001). contactSummary = 병원에서 드린 안내 */
    public record Sections(Boolean petInfo, Boolean nextSchedules, Boolean history, Boolean contactSummary,
            @JsonAnySetter @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Object> unknown) {
    }

    public static ReportTemplateForm of(ReportTemplate t) {
        return new ReportTemplateForm(t.title(),
                new Sections(t.showPetInfo(), t.showNextDue(), t.showHistory(), t.showGuidance(), Map.of()),
                t.historyMonths(), t.footerText(), t.careNote(), Map.of());
    }
}
