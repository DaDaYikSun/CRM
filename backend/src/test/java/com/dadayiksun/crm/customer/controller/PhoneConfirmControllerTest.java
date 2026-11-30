package com.dadayiksun.crm.customer.controller;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.dadayiksun.crm.auth.access.AuthTestSupport;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.error.GlobalExceptionHandler;
import com.dadayiksun.crm.common.security.JsonSecurityHandlers;
import com.dadayiksun.crm.common.security.SecurityConfig;
import com.dadayiksun.crm.customer.dto.PhoneConfirmResponse;
import com.dadayiksun.crm.customer.service.PhoneConfirmService;

import jakarta.servlet.http.Cookie;

/** C22 번호 확인함의 역할 검사와 응답 모양 (API 설계 2장 · 3-3, POL-ACC-011 d4). 미용사는 서버가 403으로 막는다. */
@WebMvcTest(controllers = PhoneConfirmController.class)
@Import({SecurityConfig.class, JsonSecurityHandlers.class, GlobalExceptionHandler.class})
class PhoneConfirmControllerTest {

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private PhoneConfirmService service;

    private Cookie csrf;

    @BeforeEach
    void setUp() throws Exception {
        csrf = mvc.perform(get("/api/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private ResultActions confirm(long guardianId, MockHttpSession session) throws Exception {
        return mvc.perform(post("/api/guardians/" + guardianId + "/phone-confirm").session(session).cookie(csrf)
                .header("X-XSRF-TOKEN", csrf.getValue()));
    }

    @Test
    void 데스크와_관리자는_확인할_수_있고_확인일을_받는다() throws Exception {
        when(service.confirm(7L)).thenReturn(new PhoneConfirmResponse(LocalDate.of(2026, 11, 30)));

        for (Role role : new Role[] {Role.DESK, Role.ADMIN}) {
            confirm(7L, AuthTestSupport.session(role))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.phoneCheckedAt").value("2026-11-30"));
        }
    }

    @Test
    void 미용사는_403이고_서비스를_부르지_않는다() throws Exception {
        confirm(7L, AuthTestSupport.session(Role.GROOMER))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));

        verify(service, never()).confirm(anyLong());
    }

    @Test
    void 없는_보호자는_404_공통_응답() throws Exception {
        when(service.confirm(99L)).thenThrow(new ApiException(ErrorCode.NOT_FOUND));

        confirm(99L, AuthTestSupport.session(Role.DESK))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
    }

    @Test
    void CSRF_토큰이_없으면_403() throws Exception {
        mvc.perform(post("/api/guardians/7/phone-confirm").session(AuthTestSupport.session(Role.DESK)))
                .andExpect(status().isForbidden());

        verify(service, never()).confirm(anyLong());
    }
}
