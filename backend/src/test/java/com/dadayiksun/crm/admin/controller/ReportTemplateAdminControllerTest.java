package com.dadayiksun.crm.admin.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.dadayiksun.crm.auth.access.AuthTestSupport;
import com.dadayiksun.crm.auth.access.AuthWebConfig;
import com.dadayiksun.crm.auth.access.RoleAccessFilter;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.common.audit.RuleChangeLogWriter;
import com.dadayiksun.crm.common.error.GlobalExceptionHandler;
import com.dadayiksun.crm.common.security.JsonSecurityHandlers;
import com.dadayiksun.crm.common.security.SecurityConfig;
import com.dadayiksun.crm.report.domain.ReportTemplate;
import com.dadayiksun.crm.report.service.ReportTemplateReader;
import com.dadayiksun.crm.report.service.ReportTemplateService;

import jakarta.servlet.http.Cookie;

/**
 * B-05 리포트 양식 API (FR-ADM-009, 계약 C19, #181). 관리자만 (POL-ACC-002, NFR-SEC-002).
 * 실제 ReportTemplateService를 붙여 JSON 읽기(모르는 칸 거부)부터 검사 · 이력까지 본다. DB · 이력 도구만 가짜.
 */
@WebMvcTest(controllers = ReportTemplateAdminController.class)
@Import({SecurityConfig.class, JsonSecurityHandlers.class, GlobalExceptionHandler.class, RoleAccessFilter.class,
        AuthWebConfig.class, ReportTemplateService.class})
class ReportTemplateAdminControllerTest {

    private static final String FOOTER = "진료 내용은 이 요약에 담지 않습니다. 예정일은 아이의 기록으로 계산한 날짜입니다.";
    private static final ReportTemplate DEFAULT =
            new ReportTemplate("{아이 이름}의 일정 요약", true, true, true, true, 12, FOOTER, null);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ReportTemplateReader reader;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private RuleChangeLogWriter changeLog;

    @BeforeEach
    void setUp() {
        when(reader.read()).thenReturn(DEFAULT);
        when(changeLog.log(anyString(), anyString(), any(), any())).thenReturn(true);
        when(changeLog.currentStaffId()).thenReturn(1L);
    }

    private ResultActions putAs(Role role, String body) throws Exception {
        Cookie token = mvc.perform(get("/api/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        MockHttpServletRequestBuilder request = put("/api/admin/report-template").cookie(token)
                .header("X-XSRF-TOKEN", token.getValue()).session(AuthTestSupport.session(role))
                .contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(request);
    }

    private static String body(String title, String sections, String months, String footer) {
        return "{\"title\":" + title + ",\"sections\":" + sections + ",\"historyMonths\":" + months
                + ",\"footerNote\":" + footer + "}";
    }

    private static final String ALL_ON =
            "{\"petInfo\":true,\"nextSchedules\":true,\"history\":true,\"contactSummary\":true}";

    @Test
    void 관리자는_양식을_API_모양으로_받는다() throws Exception {
        mvc.perform(get("/api/admin/report-template").session(AuthTestSupport.session(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("{아이 이름}의 일정 요약"))
                .andExpect(jsonPath("$.data.sections.petInfo").value(true))
                .andExpect(jsonPath("$.data.sections.contactSummary").value(true))
                .andExpect(jsonPath("$.data.sections.unknown").doesNotExist())
                .andExpect(jsonPath("$.data.historyMonths").value(12))
                .andExpect(jsonPath("$.data.footerNote").value(FOOTER))
                .andExpect(jsonPath("$.data.unknown").doesNotExist());
    }

    @Test
    void 데스크_미용사는_보지도_고치지도_못한다() throws Exception {
        for (Role role : new Role[] {Role.DESK, Role.GROOMER}) {
            mvc.perform(get("/api/admin/report-template").session(AuthTestSupport.session(role)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
            putAs(role, body("\"제목\"", ALL_ON, "12", "null")).andExpect(status().isForbidden());
        }
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void 항목_두_개만_켜고_저장하면_바뀐_칸만_이력에_남기고_저장한다() throws Exception {
        putAs(Role.ADMIN, body("\"{아이 이름} 일정\"",
                "{\"petInfo\":false,\"nextSchedules\":true,\"history\":true,\"contactSummary\":false}", "24",
                "\"  아래 안내  \""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections.petInfo").value(false))
                .andExpect(jsonPath("$.data.historyMonths").value(24))
                .andExpect(jsonPath("$.data.footerNote").value("아래 안내"));
        verify(changeLog).log(eq("REPORT_TEMPLATE"), eq("1"),
                eq(fields("{아이 이름}의 일정 요약", true, true, true, true, 12, FOOTER)),
                eq(fields("{아이 이름} 일정", false, true, true, false, 24, "아래 안내")));
        verify(jdbc).update(anyString(), eq("{아이 이름} 일정"), eq(false), eq(true), eq(true), eq(false), eq(24),
                eq("아래 안내"), eq(null), eq(1L));
    }

    @Test
    void 지난_이력_기간_전체는_null_아래_안내를_비우면_null() throws Exception {
        putAs(Role.ADMIN, body("\"제목\"", ALL_ON, "null", "\"  \""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.historyMonths").doesNotExist())
                .andExpect(jsonPath("$.data.footerNote").doesNotExist());
        verify(jdbc).update(anyString(), eq("제목"), eq(true), eq(true), eq(true), eq(true), eq(null), eq(null),
                eq(null), eq(1L));
    }

    @Test
    void 같은_양식을_다시_저장하면_이력도_저장도_하지_않는다() throws Exception {
        when(changeLog.log(anyString(), anyString(), any(), any())).thenReturn(false);
        putAs(Role.ADMIN, body("\"{아이 이름}의 일정 요약\"", ALL_ON, "12", "\"" + FOOTER + "\""))
                .andExpect(status().isOk());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void 항목을_모두_끄면_REPORT_SECTION_REQUIRED() throws Exception {
        putAs(Role.ADMIN, body("\"제목\"",
                "{\"petInfo\":false,\"nextSchedules\":false,\"history\":false,\"contactSummary\":false}", "12", "null"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("REPORT_SECTION_REQUIRED"))
                .andExpect(jsonPath("$.error.message")
                        .value("고른 항목이 없어 저장하지 못했습니다. 리포트에 담을 항목을 하나 이상 골라 주세요."));
        verify(changeLog, never()).log(anyString(), anyString(), any(), any());
    }

    @Test
    void 빈_제목은_필수_항목_문구() throws Exception {
        putAs(Role.ADMIN, body("\"   \"", ALL_ON, "12", "null"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.message").value("제목을(를) 입력해 주세요."))
                .andExpect(jsonPath("$.error.fields[0].field").value("title"));
    }

    @Test
    void 너무_긴_제목_아래_안내와_선택지_밖_기간은_400() throws Exception {
        String title51 = "\"" + "가".repeat(51) + "\"";
        String footer301 = "\"" + "가".repeat(301) + "\"";
        putAs(Role.ADMIN, body(title51, ALL_ON, "0", footer301))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fields[0].field").value("title"))
                .andExpect(jsonPath("$.error.fields[1].field").value("historyMonths"))
                .andExpect(jsonPath("$.error.fields[2].field").value("footerNote"));
        // 길이 끝값은 통과 (VARCHAR(50) · VARCHAR(300))
        putAs(Role.ADMIN, body("\"" + "가".repeat(50) + "\"", ALL_ON, "12", "\"" + "가".repeat(300) + "\""))
                .andExpect(status().isOk());
        // 지난 이력 기간은 1년 · 2년 · 전체만 (POL-RPT-001, #285): 6 · 36개월은 400
        for (String months : new String[] {"6", "36"}) {
            putAs(Role.ADMIN, body("\"제목\"", ALL_ON, months, "null"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.fields[0].field").value("historyMonths"));
        }
    }

    @Test
    void 진료_내용_같은_모르는_항목을_넣으면_거부한다() throws Exception {
        putAs(Role.ADMIN, body("\"제목\"",
                "{\"petInfo\":true,\"nextSchedules\":true,\"history\":true,\"contactSummary\":true,\"medicalNotes\":true}",
                "12", "null"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fields[0].field").value("sections.medicalNotes"));
        putAs(Role.ADMIN, "{\"title\":\"제목\",\"sections\":" + ALL_ON
                + ",\"historyMonths\":12,\"footerNote\":null,\"showMedical\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fields[0].field").value("showMedical"));
        verify(changeLog, never()).log(anyString(), anyString(), any(), any());
    }

    @Test
    void 병원_공통_진료_상담_홈케어_안내를_저장하고_500자를_넘으면_400() throws Exception {
        String withCare = "{\"title\":\"제목\",\"sections\":" + ALL_ON
                + ",\"historyMonths\":12,\"footerNote\":null,\"careNote\":\"  산책 뒤 발을 닦아 주세요  \"}";
        putAs(Role.ADMIN, withCare)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.careNote").value("산책 뒤 발을 닦아 주세요"));
        verify(jdbc).update(anyString(), eq("제목"), eq(true), eq(true), eq(true), eq(true), eq(12), eq(null),
                eq("산책 뒤 발을 닦아 주세요"), eq(1L));
        String care501 = "{\"title\":\"제목\",\"sections\":" + ALL_ON
                + ",\"historyMonths\":12,\"footerNote\":null,\"careNote\":\"" + "가".repeat(501) + "\"}";
        putAs(Role.ADMIN, care501)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fields[0].field").value("careNote"));
        // 감기는 줄도 센다: 50자마다 한 줄, 합쳐 5줄까지 (PR #420 리뷰). 100자 줄 3개 = 6줄 → 400
        String care3LongLines = "{\"title\":\"제목\",\"sections\":" + ALL_ON
                + ",\"historyMonths\":12,\"footerNote\":null,\"careNote\":\"" + ("가".repeat(100) + "\\n").repeat(2)
                + "가".repeat(100) + "\"}";
        putAs(Role.ADMIN, care3LongLines)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fields[0].field").value("careNote"));
        // 줄 수는 5줄까지 (A4 한 장, POL-RPT-003, PR #420 리뷰)
        String care6Lines = "{\"title\":\"제목\",\"sections\":" + ALL_ON
                + ",\"historyMonths\":12,\"footerNote\":null,\"careNote\":\"" + "가\\n".repeat(5) + "가\"}";
        putAs(Role.ADMIN, care6Lines)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fields[0].field").value("careNote"));
    }

    @Test
    void 항목_칸이_빠지면_400() throws Exception {
        putAs(Role.ADMIN, body("\"제목\"", "{\"petInfo\":true}", "12", "null"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fields[0].field").value("sections"));
    }

    private static Map<String, Object> fields(String title, boolean pet, boolean next, boolean history,
            boolean contact, Integer months, String footer) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("title", title);
        m.put("petInfo", pet);
        m.put("nextSchedules", next);
        m.put("history", history);
        m.put("contactSummary", contact);
        m.put("historyMonths", months);
        m.put("footerNote", footer);
        m.put("careNote", null);
        return m;
    }
}
