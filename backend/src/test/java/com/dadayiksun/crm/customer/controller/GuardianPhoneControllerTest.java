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
import com.dadayiksun.crm.customer.service.GuardianPhoneConfirmService;

import jakarta.servlet.http.Cookie;

/** C22 번호 확인함의 역할 검사와 응답 모양 (API 설계 2장 · 3-3, FR-CUS-006, POL-ACC-011). */
@WebMvcTest(controllers = GuardianPhoneController.class)
@Import({SecurityConfig.class, JsonSecurityHandlers.class, GlobalExceptionHandler.class})
class GuardianPhoneControllerTest {

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private GuardianPhoneConfirmService confirm;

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
    void 데스크와_관리자는_확인할_수_있고_확인한_날을_돌려준다() throws Exception {
        when(confirm.confirm(7L)).thenReturn(LocalDate.of(2026, 11, 30));

        for (Role role : new Role[] {Role.DESK, Role.ADMIN}) {
            confirm(7L, AuthTestSupport.session(role))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.phoneCheckedAt").value("2026-11-30"));
        }
    }

    @Test
    void 미용사는_403() throws Exception {
        confirm(7L, AuthTestSupport.session(Role.GROOMER)).andExpect(status().isForbidden());
        verify(confirm, never()).confirm(anyLong());
    }

    @Test
    void 없는_보호자는_404_공통_응답() throws Exception {
        when(confirm.confirm(99L)).thenThrow(new ApiException(ErrorCode.NOT_FOUND));

        confirm(99L, AuthTestSupport.session(Role.DESK))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
    }
}
