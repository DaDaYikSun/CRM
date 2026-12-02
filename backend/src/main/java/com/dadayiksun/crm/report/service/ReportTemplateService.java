package com.dadayiksun.crm.report.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.audit.RuleChangeLogWriter;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.report.domain.ReportTemplate;
import com.dadayiksun.crm.report.dto.ReportTemplateForm;
import com.dadayiksun.crm.report.dto.ReportTemplateForm.Sections;

/**
 * B-05 리포트 양식 저장 (계약 C19, FR-ADM-009, POL-RPT-001 · 002, #181). {@code report_template}의 주인은 report다 (API 설계 3-10, R4).
 * 저장하면 바뀐 칸만 {@code change_log}에 RULE_CHANGE(REPORT_TEMPLATE)로 남긴다 (FR-ADM-006, T8). 바뀐 칸이 없으면 쓰지 않는다
 * (같은 요청을 두 번 보내도 이력은 한 번). 줄 수(12 · 5)는 고정값이라 양식에 없다 (POL-RPT-003).
 * report_template은 묶음 대표가 아니라 Repository 없이 JDBC로 쓴다 (K16 ④, {@link ReportTemplateReader}와 같음).
 */
@Service
@Transactional
public class ReportTemplateService {

    static final String TARGET_TYPE = "REPORT_TEMPLATE";
    /** 행은 1개로 고정 (DB 4-13 CHECK report_template_id = 1) */
    static final String TARGET_ID = "1";
    /** 컬럼 길이 (DB 4-13 title VARCHAR(50), footer_text VARCHAR(300), care_note VARCHAR(500)) */
    static final int TITLE_MAX = 50;
    static final int FOOTER_MAX = 300;
    /** care_note VARCHAR(500) (V9, #413) */
    static final int CARE_MAX = 500;
    /** 안내 줄 수 상한. A4 한 장에 들어가게 (POL-RPT-003 고정값, 지난 이력 12줄 · 연락 5줄과 같은 방식, PR #420 리뷰) */
    static final int CARE_MAX_LINES = 5;
    /**
     * 화면에서 감기는 줄도 세려고, 한 줄을 이 글자 수마다 한 줄로 센다. A4 본문 폭(186mm) · 9.5pt에 55자 안팎이 들어가
     * 여유를 두었다 (PR #420 리뷰: 줄바꿈 없이 긴 줄이 감겨 두 장이 되지 않게)
     */
    static final int CARE_LINE_CHARS = 50;
    /** 지난 이력 기간은 최근 1년 · 최근 2년 · 전체(null) 셋만 받는다. 그 밖의 개월 수는 서버도 받지 않는다 (POL-RPT-001, #285) */
    static final Set<Integer> HISTORY_MONTHS_CHOICES = Set.of(12, 24);

    private final ReportTemplateReader reader;
    private final JdbcTemplate jdbc;
    private final RuleChangeLogWriter changeLog;

    public ReportTemplateService(ReportTemplateReader reader, JdbcTemplate jdbc, RuleChangeLogWriter changeLog) {
        this.reader = reader;
        this.jdbc = jdbc;
        this.changeLog = changeLog;
    }

    @Transactional(readOnly = true)
    public ReportTemplateForm get() {
        return ReportTemplateForm.of(reader.read());
    }

    public ReportTemplateForm save(ReportTemplateForm form) {
        ReportTemplate next = validate(form);
        // 동시에 저장하면 이력의 이전 값과 실제 저장 값이 어긋나지 않게, 읽기 전에 양식 행을 잠근다 (PR #286 CodeRabbit)
        jdbc.query("SELECT report_template_id FROM report_template WHERE report_template_id = 1 FOR UPDATE", rs -> null);
        ReportTemplate before = reader.read();
        if (changeLog.log(TARGET_TYPE, TARGET_ID, fields(before), fields(next))) {
            jdbc.update("""
                    UPDATE report_template SET title = ?, show_pet_info = ?, show_next_due = ?, show_history = ?,
                      show_guidance = ?, history_months = ?, footer_text = ?, care_note = ?, updated_by = ?
                    WHERE report_template_id = 1
                    """, next.title(), next.showPetInfo(), next.showNextDue(), next.showHistory(), next.showGuidance(),
                    next.historyMonths(), next.footerText(), next.careNote(), changeLog.currentStaffId());
        }
        return ReportTemplateForm.of(next);
    }

    /** 칸 검사 → 항목이 하나도 없으면 REPORT_SECTION_REQUIRED (정책 4-2, DB 4-13 CHECK) */
    static ReportTemplate validate(ReportTemplateForm form) {
        List<ErrorResponse.FieldError> errors = new ArrayList<>();
        if (form == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, ErrorCode.VALIDATION_FALLBACK_MESSAGE);
        }
        unknownFields("", form.unknown(), errors);
        String title = form.title() == null ? "" : form.title().strip();
        if (title.isEmpty()) {
            String message = ErrorCode.required("제목");
            errors.add(new ErrorResponse.FieldError("title", message));
        } else if (title.codePointCount(0, title.length()) > TITLE_MAX) {
            errors.add(invalid("title"));
        }
        Sections s = form.sections();
        if (s == null || s.petInfo() == null || s.nextSchedules() == null || s.history() == null
                || s.contactSummary() == null) {
            errors.add(invalid("sections"));
        } else {
            unknownFields("sections.", s.unknown(), errors);
        }
        Integer months = form.historyMonths();
        if (months != null && !HISTORY_MONTHS_CHOICES.contains(months)) {
            errors.add(invalid("historyMonths"));
        }
        String footer = form.footerNote() == null || form.footerNote().isBlank() ? null : form.footerNote().strip();
        if (footer != null && footer.codePointCount(0, footer.length()) > FOOTER_MAX) {
            errors.add(invalid("footerNote"));
        }
        String care = form.careNote() == null || form.careNote().isBlank() ? null : form.careNote().strip();
        if (care != null && (care.codePointCount(0, care.length()) > CARE_MAX
                || careLines(care) > CARE_MAX_LINES)) {
            errors.add(invalid("careNote"));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors.get(0).message(), List.copyOf(errors));
        }
        if (!s.petInfo() && !s.nextSchedules() && !s.history() && !s.contactSummary()) {
            throw new ApiException(ErrorCode.REPORT_SECTION_REQUIRED);
        }
        return new ReportTemplate(title, s.petInfo(), s.nextSchedules(), s.history(), s.contactSummary(), months,
                footer, care);
    }

    /** 이력에 남기는 칸 이름은 API 칸 이름 (#175가 isMajor · defaultGroomWeeks로 남긴 것과 같게). 값에 null이 있어 Map.of를 쓰지 않는다 */
    private static Map<String, Object> fields(ReportTemplate t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", t.title());
        m.put("petInfo", t.showPetInfo());
        m.put("nextSchedules", t.showNextDue());
        m.put("history", t.showHistory());
        m.put("contactSummary", t.showGuidance());
        m.put("historyMonths", t.historyMonths());
        m.put("footerNote", t.footerText());
        m.put("careNote", t.careNote());
        return m;
    }

    /** 리포트에 보일 줄 수: 줄바꿈(\R)으로 나눈 줄마다 50자를 한 줄로 센다 (빈 줄도 한 줄). 화면 careNoteError와 같은 규칙 */
    static int careLines(String care) {
        int lines = 0;
        for (String line : care.split("\\R", -1)) {
            int chars = line.codePointCount(0, line.length());
            lines += Math.max(1, (chars + CARE_LINE_CHARS - 1) / CARE_LINE_CHARS);
        }
        return lines;
    }

    private static void unknownFields(String prefix, Map<String, Object> unknown, List<ErrorResponse.FieldError> errors) {
        if (unknown != null) {
            unknown.keySet().forEach(name -> errors.add(invalid(prefix + name)));
        }
    }

    private static ErrorResponse.FieldError invalid(String field) {
        return new ErrorResponse.FieldError(field, ErrorCode.VALIDATION_FALLBACK_MESSAGE);
    }
}
