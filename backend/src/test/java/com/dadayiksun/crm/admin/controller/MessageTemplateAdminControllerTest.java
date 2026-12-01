package com.dadayiksun.crm.admin.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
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
import com.dadayiksun.crm.common.audit.CurrentStaffAuditor;
import com.dadayiksun.crm.common.audit.RuleChangeLogWriter;
import com.dadayiksun.crm.common.error.GlobalExceptionHandler;
import com.dadayiksun.crm.common.security.JsonSecurityHandlers;
import com.dadayiksun.crm.common.security.SecurityConfig;
import com.dadayiksun.crm.common.setting.SettingKey;
import com.dadayiksun.crm.common.setting.SettingService;
import com.dadayiksun.crm.contact.service.HospitalInfoService;
import com.dadayiksun.crm.contact.service.MessageTemplateService;

import jakarta.servlet.http.Cookie;

/**
 * B-04 문자 문구 · 병원 정보 API (FR-ADM-008, 계약 C18, #180). 관리자만 (POL-ACC-002, NFR-SEC-002).
 * 실제 MessageTemplateService · HospitalInfoService · RuleChangeLogWriter를 붙여 검사부터 이력 INSERT까지 본다. DB · 설정만 가짜.
 */
@WebMvcTest(controllers = MessageTemplateAdminController.class)
@Import({SecurityConfig.class, JsonSecurityHandlers.class, GlobalExceptionHandler.class, RoleAccessFilter.class,
        AuthWebConfig.class, MessageTemplateService.class, HospitalInfoService.class, RuleChangeLogWriter.class,
        CurrentStaffAuditor.class})
class MessageTemplateAdminControllerTest {

    private static final String VACCINE_DEFAULT =
            "[{병원 이름}] {아이 이름}의 {접종 종류} 접종 예정일은 {예정일}입니다. 방문 전 {병원 전화번호}로 예약해 주세요.";
    private static final String GROOMING_DEFAULT =
            "[{병원 이름}] {아이 이름}의 다음 미용 예정일은 {예정일} 무렵입니다. 원하시는 날짜를 {병원 전화번호}로 알려 주세요.";
    private static final String MISSING =
            "필수 칸이 빠져 저장하지 못했습니다. 문구에 '{아이 이름}'과 '{예정일}'을 넣어 주세요.";
    private static final String CHANGE_LOG = "INSERT INTO change_log";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private SettingService settings;

    @BeforeEach
    void setUp() {
        when(jdbc.queryForList(startsWith("SELECT template_code, body, default_body FROM message_template ORDER")))
                .thenReturn(List.of(row("VACCINE", VACCINE_DEFAULT), row("GROOMING", GROOMING_DEFAULT)));
        when(jdbc.queryForList(contains("FOR UPDATE"), eq("VACCINE"))).thenReturn(List.of(row("VACCINE", "{아이 이름} {예정일} 예전")));
        when(settings.getString(SettingKey.HOSPITAL_NAME)).thenReturn("다다익선 동물병원");
        when(settings.getString(SettingKey.HOSPITAL_PHONE)).thenReturn("0200000000");
    }

    private static Map<String, Object> row(String code, String body) {
        return Map.of("template_code", code, "body", body, "default_body",
                "VACCINE".equals(code) ? VACCINE_DEFAULT : GROOMING_DEFAULT);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Role role, String body) throws Exception {
        Cookie token = mvc.perform(get("/api/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        request.cookie(token).header("X-XSRF-TOKEN", token.getValue()).session(AuthTestSupport.session(1L, role));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    @Test
    void 관리자는_문구_두_개와_병원_정보를_받는다() throws Exception {
        mvc.perform(get("/api/admin/message-templates").session(AuthTestSupport.session(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].code").value("VACCINE"))
                .andExpect(jsonPath("$.data[0].defaultBody").value(VACCINE_DEFAULT))
                .andExpect(jsonPath("$.data[1].code").value("GROOMING"));
        mvc.perform(get("/api/admin/hospital").session(AuthTestSupport.session(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("다다익선 동물병원"))
                .andExpect(jsonPath("$.data.phone").value("0200000000"));
    }

    @Test
    void 데스크_미용사는_보지도_고치지도_못한다() throws Exception {
        for (Role role : new Role[] {Role.DESK, Role.GROOMER}) {
            mvc.perform(get("/api/admin/message-templates").session(AuthTestSupport.session(role)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
            mvc.perform(get("/api/admin/hospital").session(AuthTestSupport.session(role)))
                    .andExpect(status().isForbidden());
            send(put("/api/admin/message-templates"), role, "{\"code\":\"VACCINE\",\"body\":\"{아이 이름} {예정일}\"}")
                    .andExpect(status().isForbidden());
            send(post("/api/admin/message-templates/VACCINE/reset"), role, null).andExpect(status().isForbidden());
            send(put("/api/admin/hospital"), role, "{\"name\":\"병원\",\"phone\":\"0200000000\"}")
                    .andExpect(status().isForbidden());
        }
        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verify(settings, never()).updateString(anyString(), anyString(), anyLong());
    }

    @Test
    void 아이_이름이나_예정일이_빠진_문구는_400이고_저장하지_않는다() throws Exception {
        for (String body : new String[] {"{아이 이름}의 접종 안내", "{예정일}에 오세요", "   "}) {
            send(put("/api/admin/message-templates"), Role.ADMIN, "{\"code\":\"VACCINE\",\"body\":\"" + body + "\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("TEMPLATE_PLACEHOLDER_MISSING"))
                    .andExpect(jsonPath("$.error.message").value(MISSING));
        }
        send(put("/api/admin/message-templates"), Role.ADMIN, "{\"code\":\"HOTEL\",\"body\":\"{아이 이름} {예정일}\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        String tooLong = "{아이 이름} {예정일}" + "가".repeat(1000);
        send(put("/api/admin/message-templates"), Role.ADMIN, "{\"code\":\"VACCINE\",\"body\":\"" + tooLong + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.fields[0].field").value("body"));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void 가장_긴_값으로_채운_문자가_1000자면_저장하고_넘으면_400() throws Exception {
        // #321. {아이 이름} 30자 + {예정일} 가장 긴 17자 + 953자 = 1000자 (채우기 전 965자)
        String exact = "{아이 이름}{예정일}" + "가".repeat(953);
        send(put("/api/admin/message-templates"), Role.ADMIN, "{\"code\":\"VACCINE\",\"body\":\"" + exact + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.body").value(exact));
        verify(jdbc).update(startsWith("UPDATE message_template"), eq(exact), eq(1L), eq("VACCINE"));

        String over = exact + "가";
        send(put("/api/admin/message-templates"), Role.ADMIN, "{\"code\":\"VACCINE\",\"body\":\"" + over + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.message").value("입력한 값을 확인해 주세요."))
                .andExpect(jsonPath("$.error.fields[0].field").value("body"))
                .andExpect(jsonPath("$.error.fields[0].message").value("입력한 값을 확인해 주세요."));
        verify(jdbc, never()).update(startsWith("UPDATE message_template"), eq(over), anyLong(), anyString());
    }

    @Test
    void 병원_이름_100자로_채우면_1000자를_넘는_문구는_채우기_전_1000자_안이어도_400() throws Exception {
        // 채우기 전 19 + 900 = 919자. 채우면 {병원 이름} 100 + {아이 이름} 30 + {예정일} 17 + 900 = 1047자
        String body = "{병원 이름}{아이 이름}{예정일}" + "가".repeat(900);
        send(put("/api/admin/message-templates"), Role.ADMIN, "{\"code\":\"GROOMING\",\"body\":\"" + body + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fields[0].field").value("body"));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void 문구를_고치면_전_후_문구를_이력에_남기고_저장한다() throws Exception {
        send(put("/api/admin/message-templates"), Role.ADMIN,
                "{\"code\":\"VACCINE\",\"body\":\"  {아이 이름}의 {예정일} 안내  \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.body").value("{아이 이름}의 {예정일} 안내"))
                .andExpect(jsonPath("$.data.defaultBody").value(VACCINE_DEFAULT));

        verify(jdbc).update(startsWith(CHANGE_LOG), eq("MESSAGE_TEMPLATE"), eq("VACCINE"),
                eq("{\"body\":\"{아이 이름} {예정일} 예전\"}"), eq("{\"body\":\"{아이 이름}의 {예정일} 안내\"}"), eq(1L));
        verify(jdbc).update(startsWith("UPDATE message_template"), eq("{아이 이름}의 {예정일} 안내"), eq(1L), eq("VACCINE"));
    }

    @Test
    void 같은_문구를_다시_저장하면_이력도_저장도_없다() throws Exception {
        send(put("/api/admin/message-templates"), Role.ADMIN, "{\"code\":\"VACCINE\",\"body\":\"{아이 이름} {예정일} 예전\"}")
                .andExpect(status().isOk());

        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void 기본_문구로_되돌리면_정책_4_3_문구로_돌아간다() throws Exception {
        send(post("/api/admin/message-templates/VACCINE/reset"), Role.ADMIN, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.body").value(VACCINE_DEFAULT));

        verify(jdbc).update(startsWith(CHANGE_LOG), eq("MESSAGE_TEMPLATE"), eq("VACCINE"), anyString(), anyString(), eq(1L));
        verify(jdbc).update(startsWith("UPDATE message_template"), eq(VACCINE_DEFAULT), eq(1L), eq("VACCINE"));
        send(post("/api/admin/message-templates/HOTEL/reset"), Role.ADMIN, null).andExpect(status().isNotFound());
    }

    @Test
    void 병원_이름만_바꾸면_이름만_이력에_남고_번호는_숫자만_저장한다() throws Exception {
        send(put("/api/admin/hospital"), Role.ADMIN, "{\"name\":\" 우리동물병원 \",\"phone\":\"02-0000-0000\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("우리동물병원"))
                .andExpect(jsonPath("$.data.phone").value("0200000000"));

        verify(jdbc, times(1)).update(startsWith(CHANGE_LOG), eq("SETTING"), eq("HOSPITAL_NAME"),
                eq("{\"value\":\"다다익선 동물병원\"}"), eq("{\"value\":\"우리동물병원\"}"), eq(1L));
        verify(jdbc, never()).update(startsWith(CHANGE_LOG), eq("SETTING"), eq("HOSPITAL_PHONE"), any(), any(), any());
        verify(settings).updateString(SettingKey.HOSPITAL_NAME, "우리동물병원", 1L);
        verify(settings, never()).updateString(eq(SettingKey.HOSPITAL_PHONE), anyString(), anyLong());
    }

    @Test
    void 병원_전화번호에_숫자가_아닌_글자가_있거나_비면_400() throws Exception {
        send(put("/api/admin/hospital"), Role.ADMIN, "{\"name\":\"우리동물병원\",\"phone\":\"02-abc-0000\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fields[0].field").value("phone"))
                .andExpect(jsonPath("$.error.message").value("입력한 값을 확인해 주세요."));
        send(put("/api/admin/hospital"), Role.ADMIN, "{\"name\":\"\",\"phone\":\" - \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value("병원 이름을(를) 입력해 주세요."))
                .andExpect(jsonPath("$.error.fields[1].message").value("병원 전화번호을(를) 입력해 주세요."));
        verify(settings, never()).updateString(anyString(), anyString(), anyLong());
    }
}
