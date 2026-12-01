package com.dadayiksun.crm.customer.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.dadayiksun.crm.auth.access.AuthTestSupport;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.common.error.GlobalExceptionHandler;
import com.dadayiksun.crm.common.security.JsonSecurityHandlers;
import com.dadayiksun.crm.common.security.SecurityConfig;
import com.dadayiksun.crm.customer.dto.PetProfilePatch;
import com.dadayiksun.crm.customer.service.PetProfileService;
import com.dadayiksun.crm.customer.service.RainbowMarkService;
import com.dadayiksun.crm.customer.service.RainbowRevertService;

import jakarta.servlet.http.Cookie;

/**
 * {@code PATCH /api/pets/{id}}에 실제 JSON을 보내 등록번호 · 펫보험의 '칸 없음'과 'null'이 서비스까지 갈려 가는지 본다
 * (FR-CUS-004, #169, PR #283 리뷰, #325). 서비스 테스트(PetProfileAndRevertTest)는 NullNode를 직접 넣어 Jackson 변환을 보지 못한다.
 * 칸이 없으면 Java {@code null}(그대로), 값이 null이면 {@code NullNode}(비움 · 펫보험 '모름')이어야 한다.
 */
@WebMvcTest(controllers = PetProfileController.class)
@Import({SecurityConfig.class, JsonSecurityHandlers.class, GlobalExceptionHandler.class})
class PetProfilePatchJsonTest {

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private PetProfileService profile;
    @MockitoBean
    private RainbowRevertService revert;
    @MockitoBean
    private RainbowMarkService mark;

    private Cookie csrf;

    @BeforeEach
    void setUp() throws Exception {
        csrf = mvc.perform(get("/api/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private PetProfilePatch send(String json) throws Exception {
        mvc.perform(patch("/api/pets/5").session(AuthTestSupport.session(Role.DESK)).cookie(csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk());
        ArgumentCaptor<PetProfilePatch> captor = ArgumentCaptor.forClass(PetProfilePatch.class);
        verify(profile).update(eq(5L), captor.capture());
        return captor.getValue();
    }

    @Test
    void 칸이_없으면_자바_null이라_그대로_둔다() throws Exception {
        PetProfilePatch p = send("{\"name\":\"보리\"}");

        assertThat(p.name()).isEqualTo("보리");
        assertThat(p.registrationNo()).isNull();
        assertThat(p.hasPetInsurance()).isNull();
    }

    @Test
    void 값이_null이면_NullNode라_비우거나_모름으로_바꾼다() throws Exception {
        PetProfilePatch p = send("{\"registrationNo\":null,\"hasPetInsurance\":null}");

        assertThat(p.registrationNo()).isNotNull();
        assertThat(p.registrationNo().isNull()).isTrue();
        assertThat(p.hasPetInsurance()).isNotNull();
        assertThat(p.hasPetInsurance().isNull()).isTrue();
    }

    @Test
    void 값이_있으면_그_값의_노드로_온다() throws Exception {
        PetProfilePatch p = send("""
                {"registrationNo":"D-0001","hasPetInsurance":false,"birthDate":"2023-05-02","weightKg":4.5,"coatTypeId":3}
                """);

        assertThat(p.registrationNo().isTextual()).isTrue();
        assertThat(p.registrationNo().asText()).isEqualTo("D-0001");
        assertThat(p.hasPetInsurance().isBoolean()).isTrue();
        assertThat(p.hasPetInsurance().booleanValue()).isFalse();
        assertThat(p.birthDate()).isEqualTo(LocalDate.of(2023, 5, 2));
        assertThat(p.weightKg()).isEqualByComparingTo(new BigDecimal("4.5"));
        assertThat(p.coatTypeId()).isEqualTo(3L);
    }

    @Test
    void 한_칸은_null_다른_칸은_없음이면_따로_갈린다() throws Exception {
        PetProfilePatch p = send("{\"hasPetInsurance\":null}");

        assertThat(p.registrationNo()).isNull(); // 칸 없음 → 그대로
        assertThat(p.hasPetInsurance()).isNotNull(); // null → 모름
        assertThat(p.hasPetInsurance().isNull()).isTrue();
    }
}
