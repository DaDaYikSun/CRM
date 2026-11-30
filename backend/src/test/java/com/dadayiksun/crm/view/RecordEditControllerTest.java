package com.dadayiksun.crm.view;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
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
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.common.web.IdempotencyFilter;
import com.dadayiksun.crm.contact.controller.ContactEditController;
import com.dadayiksun.crm.contact.service.ContactEditService;
import com.dadayiksun.crm.visit.controller.VisitEditController;
import com.dadayiksun.crm.visit.service.VisitEditService;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.Cookie;

/**
 * 기록 수정 · 수정 이력 API (C20, API 설계 2장 · 3-5 · 3-6 · 3-7, #178): 주소 · 응답 모양, 역할 제한(POL-ACC-011, T3),
 * EDIT_NOT_ALLOWED 문구(정책 4-2), 저장 두 번 막기(K15). 본인 · 당일 판단 자체는 서비스 단위 테스트가 본다.
 */
@WebMvcTest(controllers = {VisitEditController.class, ContactEditController.class, EditHistoryController.class})
@Import({SecurityConfig.class, JsonSecurityHandlers.class, GlobalExceptionHandler.class, EditHistoryReader.class})
class RecordEditControllerTest {

    private static final String EDIT_NOT_ALLOWED = "이 기록은 고칠 수 없습니다. 본인이 남긴 기록만, 남긴 날에만 고칠 수 있습니다.";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;
    @MockitoBean
    private VisitEditService visits;
    @MockitoBean
    private ContactEditService contacts;
    @MockitoBean
    private JdbcTemplate jdbc;

    private Cookie csrf;

    @BeforeEach
    void setUp() throws Exception {
        csrf = mvc.perform(get("/api/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private ResultActions patchJson(String url, String body, MockHttpSession session, String key) throws Exception {
        return mvc.perform(patch(url).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())
                .header(IdempotencyFilter.HEADER, key).contentType(MediaType.APPLICATION_JSON).content(body)
                .session(session));
    }

    @Test
    void 방문_수정은_200이고_같은_키로_두_번_보내도_한_번만_고친다() throws Exception {
        MockHttpSession desk = AuthTestSupport.session(3L, Role.DESK);
        when(visits.edit(eq(15L), any(), any())).thenReturn(new VisitEditService.Response(15, true));

        patchJson("/api/visits/15", "{\"memo\":\"기침\"}", desk, "k1").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.visitId").value(15))
                .andExpect(jsonPath("$.data.edited").value(true));
        patchJson("/api/visits/15", "{\"memo\":\"기침\"}", desk, "k1").andExpect(status().isOk());

        verify(visits, times(1)).edit(eq(15L), any(), any());
    }

    @Test
    void 고칠_수_없는_기록은_403_EDIT_NOT_ALLOWED와_정책_문구() throws Exception {
        when(visits.edit(eq(16L), any(), any())).thenThrow(new ApiException(ErrorCode.EDIT_NOT_ALLOWED));

        patchJson("/api/visits/16", "{\"memo\":\"x\"}", AuthTestSupport.session(3L, Role.DESK), "k2")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("EDIT_NOT_ALLOWED"))
                .andExpect(jsonPath("$.error.message").value(EDIT_NOT_ALLOWED));
    }

    @Test
    void 미용사도_방문_수정_API는_부를_수_있다_본인_미용_기록_검사는_서비스가_한다() throws Exception {
        when(visits.edit(eq(17L), any(), any())).thenReturn(new VisitEditService.Response(17, true));

        patchJson("/api/visits/17", "{\"memo\":\"부분 미용\"}", AuthTestSupport.session(4L, Role.GROOMER), "k3")
                .andExpect(status().isOk());
    }

    @Test
    void 연락_수정은_관리자_데스크만_미용사는_403() throws Exception {
        when(contacts.edit(eq(88L), any(), anyLong())).thenReturn(new ContactEditService.Response(88, true));

        patchJson("/api/contacts/88", "{\"memo\":\"부재\"}", AuthTestSupport.session(3L, Role.DESK), "k4")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.contactLogId").value(88));
        patchJson("/api/contacts/88", "{\"memo\":\"부재\"}", AuthTestSupport.session(4L, Role.GROOMER), "k5")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("FORBIDDEN"));

        verify(contacts, times(1)).edit(eq(88L), any(), anyLong());
    }

    @SuppressWarnings("unchecked")
    private void stubHistory(String targetType, String targetId, String beforeJson, String afterJson) throws Exception {
        var item = new EditHistoryReader.Item(json.readTree(beforeJson), json.readTree(afterJson), "데스크 직원",
                LocalDateTime.of(2026, 11, 24, 11, 2).atZone(KstClock.ZONE).toOffsetDateTime());
        when(jdbc.query(contains("RECORD_EDIT"), any(RowMapper.class), eq(targetType), eq(targetId)))
                .thenReturn(List.of(item));
    }

    @Test
    void 수정_이력은_모든_직원이_본다_전후_값_고친_직원_시간() throws Exception {
        when(jdbc.queryForList(contains("FROM visit"), eq(String.class), eq(17L))).thenReturn(List.of("GROOMING"));
        stubHistory("VISIT", "17", "{\"memo\":\"기침\"}", "{\"memo\":\"기침, 다음 접종 때 확인\"}");

        for (Role role : Role.values()) {
            mvc.perform(get("/api/edit-history?targetType=VISIT&targetId=17").session(AuthTestSupport.session(role)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].before.memo").value("기침"))
                    .andExpect(jsonPath("$.data[0].after.memo").value("기침, 다음 접종 때 확인"))
                    .andExpect(jsonPath("$.data[0].staffName").value("데스크 직원"))
                    .andExpect(jsonPath("$.data[0].changedAt").value("2026-11-24T11:02:00+09:00"));
        }
    }

    @Test
    void 미용사는_접종_방문과_연락_기록의_이력을_볼_수_없다() throws Exception {
        when(jdbc.queryForList(contains("FROM visit"), eq(String.class), eq(15L))).thenReturn(List.of("VACCINE"));
        MockHttpSession groomer = AuthTestSupport.session(4L, Role.GROOMER);

        mvc.perform(get("/api/edit-history?targetType=VISIT&targetId=15").session(groomer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/edit-history?targetType=CONTACT_LOG&targetId=88").session(groomer))
                .andExpect(status().isForbidden());
        verify(jdbc, never()).query(contains("RECORD_EDIT"), any(RowMapper.class), any(), any());
    }

    @Test
    void 미용사에게_데려온_사람_번호는_뒤_4자리만() throws Exception {
        when(jdbc.queryForList(contains("FROM visit"), eq(String.class), eq(17L))).thenReturn(List.of("GROOMING"));
        stubHistory("VISIT", "17", "{\"broughtByPhone\":null}", "{\"broughtByPhone\":\"01012340000\"}");

        mvc.perform(get("/api/edit-history?targetType=VISIT&targetId=17")
                        .session(AuthTestSupport.session(4L, Role.GROOMER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].after.broughtByPhone").value("0000"));
    }

    @Test
    void 대상_종류가_없거나_틀리면_400_없는_기록은_404() throws Exception {
        MockHttpSession desk = AuthTestSupport.session(3L, Role.DESK);
        mvc.perform(get("/api/edit-history?targetId=17").session(desk)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/edit-history?targetType=PET&targetId=17").session(desk))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/edit-history?targetType=VISIT&targetId=abc").session(desk))
                .andExpect(status().isBadRequest());
        when(jdbc.queryForList(contains("FROM visit"), eq(String.class), eq(99L))).thenReturn(List.of());
        mvc.perform(get("/api/edit-history?targetType=VISIT&targetId=99").session(desk))
                .andExpect(status().isNotFound());
    }
}
