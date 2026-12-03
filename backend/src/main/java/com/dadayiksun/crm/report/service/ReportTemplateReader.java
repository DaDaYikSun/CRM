package com.dadayiksun.crm.report.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.dadayiksun.crm.report.domain.ReportTemplate;

/**
 * 계약 C19 양식 읽기 (API 설계 3-9 · 3-10, POL-RPT-001). {@code report_template}의 주인은 report다 (R4).
 * 행은 V1이 넣은 1개뿐이다 (CHECK report_template_id = 1). 양식 저장 화면(B-05)은 #181.
 * report_template은 묶음 대표(애그리거트 7개)가 아니라 Repository 없이 조회 쿼리만 둔다 (K16 ④).
 */
@Service
public class ReportTemplateReader {

    private final JdbcTemplate jdbc;

    public ReportTemplateReader(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ReportTemplate read() {
        return jdbc.queryForObject("""
                SELECT title, show_pet_info, show_next_due, show_history, show_guidance, history_months, footer_text, care_note
                FROM report_template WHERE report_template_id = 1
                """, (rs, i) -> new ReportTemplate(rs.getString("title"), rs.getBoolean("show_pet_info"),
                rs.getBoolean("show_next_due"), rs.getBoolean("show_history"), rs.getBoolean("show_guidance"),
                rs.getObject("history_months", Integer.class), rs.getString("footer_text"), rs.getString("care_note")));
    }
}
