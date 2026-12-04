package com.dadayiksun.crm.customer.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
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
import com.dadayiksun.crm.customer.service.PetPhotoService;

import jakarta.servlet.http.Cookie;

/** 아이 사진 API의 역할 검사 · 응답 모양 (#169, API 설계 2장 · 3-3, POL-ACC-011). 미용사는 올리기 · 받기 모두 403. */
@WebMvcTest(controllers = PetPhotoController.class)
@Import({SecurityConfig.class, JsonSecurityHandlers.class, GlobalExceptionHandler.class})
class PetPhotoControllerTest {

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private PetPhotoService photos;

    private Cookie csrf;
    private final MockMultipartFile png = new MockMultipartFile("file", "a.png", "image/png", new byte[] {1});

    @BeforeEach
    void setUp() throws Exception {
        csrf = mvc.perform(get("/api/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private ResultActions upload(MockHttpSession session) throws Exception {
        return mvc.perform(multipart("/api/pets/12/photo").file(png).session(session).cookie(csrf)
                .header("X-XSRF-TOKEN", csrf.getValue()));
    }

    @Test
    void 데스크와_관리자는_올리고_photoUrl을_받는다() throws Exception {
        when(photos.upload(eq(12L), any())).thenReturn("/api/pets/12/photo?v=12-a.png");

        for (Role role : new Role[] {Role.DESK, Role.ADMIN}) {
            upload(AuthTestSupport.session(role))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.photoUrl").value("/api/pets/12/photo?v=12-a.png"));
        }
    }

    @Test
    void 미용사는_올리기도_받기도_403이고_서비스를_부르지_않는다() throws Exception {
        upload(AuthTestSupport.session(Role.GROOMER))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        mvc.perform(get("/api/pets/12/photo").session(AuthTestSupport.session(Role.GROOMER)))
                .andExpect(status().isForbidden());

        verify(photos, never()).upload(anyLong(), any());
        verify(photos, never()).read(anyLong());
    }

    @Test
    void 데스크와_관리자는_사진만_지우고_미용사는_403() throws Exception {
        for (Role role : new Role[] {Role.DESK, Role.ADMIN}) {
            mvc.perform(delete("/api/pets/12/photo").session(AuthTestSupport.session(role)).cookie(csrf)
                    .header("X-XSRF-TOKEN", csrf.getValue()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.photoUrl").value(org.hamcrest.Matchers.nullValue()));
        }
        mvc.perform(delete("/api/pets/12/photo").session(AuthTestSupport.session(Role.GROOMER)).cookie(csrf)
                .header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isForbidden());
        verify(photos, org.mockito.Mockito.times(2)).delete(12L);
    }

    @Test
    void 로그인하지_않으면_사진을_받을_수_없다() throws Exception {
        mvc.perform(get("/api/pets/12/photo")).andExpect(status().isUnauthorized());

        verify(photos, never()).read(anyLong());
    }

    @Test
    void 없는_아이는_404_공통_응답() throws Exception {
        when(photos.upload(eq(99L), any())).thenThrow(new ApiException(ErrorCode.NOT_FOUND));

        mvc.perform(multipart("/api/pets/99/photo").file(png).session(AuthTestSupport.session(Role.DESK))
                .cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
    }

    @Test
    void multipart가_아닌_요청은_파일_없음으로_서비스가_판단한다() throws Exception {
        when(photos.upload(12L, null)).thenThrow(ApiException.required("file", "사진"));

        mvc.perform(post("/api/pets/12/photo").session(AuthTestSupport.session(Role.DESK)).cookie(csrf)
                .header("X-XSRF-TOKEN", csrf.getValue()).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value("사진을(를) 입력해 주세요."));
    }

    @Test
    void 사진은_저장된_형식으로_내려_주고_내용_추측을_막는다() throws Exception {
        when(photos.read(12L)).thenReturn(new PetPhotoService.Photo(new byte[] {1, 2}, "image/png"));

        mvc.perform(get("/api/pets/12/photo").session(AuthTestSupport.session(Role.DESK)))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes(new byte[] {1, 2}));
    }
}
