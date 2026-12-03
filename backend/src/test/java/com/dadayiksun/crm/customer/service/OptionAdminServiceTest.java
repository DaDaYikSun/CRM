package com.dadayiksun.crm.customer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import com.dadayiksun.crm.common.audit.RuleChangeLogWriter;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.customer.dto.OptionAdminDtos.BreedInput;
import com.dadayiksun.crm.customer.dto.OptionAdminDtos.BreedItem;
import com.dadayiksun.crm.customer.dto.OptionAdminDtos.CoatTypeItem;
import com.dadayiksun.crm.customer.dto.OptionAdminDtos.CoatTypeInput;

/** B-03 선택지 검사 (FR-ADM-005, 정책 4-2 '같은 선택지', POL-ERR-006, #182). DB 쓰기 전에 막히는 경우만 본다. */
class OptionAdminServiceTest {

    private JdbcTemplate jdbc;
    private RuleChangeLogWriter changeLog;
    private OptionAdminService service;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        changeLog = mock(RuleChangeLogWriter.class);
        service = new OptionAdminService(jdbc, changeLog);
    }

    private static ErrorCode codeOf(Throwable e) {
        return ((ApiException) e).code();
    }

    @Test
    void 이름이_비면_VALIDATION_FAILED_이름_입력_문구() {
        assertThatThrownBy(() -> service.createBreed(new BreedInput("  ", null, null, null, null, null)))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    assertThat(e.getMessage()).isEqualTo(ErrorCode.required("이름"));
                });
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void 이름이_너무_길면_VALIDATION_FAILED() {
        assertThatThrownBy(() -> service.createBreed(new BreedInput("가".repeat(51), null, null, null, null, null)))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.VALIDATION_FAILED));
    }

    @Test
    void 이름_앞뒤_공백은_전각_공백까지_지우고_저장한다() {
        when(jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class)).thenReturn(5L);

        BreedItem created = service.createBreed(new BreedInput("　 비숑 　", null, null, 3, null, null));

        assertThat(created.name()).isEqualTo("비숑");
        verify(jdbc).update(contains("INSERT INTO breed"), eq("DOG"), eq("비숑"), any(), eq(3), eq(true), any(), any());
    }

    @Test
    void 같은_이름의_품종이_있으면_OPTION_DUPLICATE이고_저장하지_않는다() {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq("DOG"), eq("말티즈"), any())).thenReturn(1);

        assertThatThrownBy(() -> service.createBreed(new BreedInput("말티즈", null, null, null, null, null)))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.OPTION_DUPLICATE));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verify(changeLog, never()).log(any(), any(), any(), any());
    }

    @Test
    void 고양이_품종은_고양이_안에서만_이름을_겹치지_않게_보고_species를_저장한다() {
        when(jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class)).thenReturn(6L);

        BreedItem created = service.createBreed(new BreedInput("먼치킨", null, null, 4, null, "CAT"));

        assertThat(created.species()).isEqualTo("CAT");
        verify(jdbc).queryForObject(contains("species = ?"), eq(Integer.class), eq("CAT"), eq("먼치킨"), any());
        verify(jdbc).update(contains("INSERT INTO breed"), eq("CAT"), eq("먼치킨"), any(), eq(4), eq(true), any(), any());
        assertThatThrownBy(() -> service.createBreed(new BreedInput("햄스터", null, null, null, null, "BIRD")))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.VALIDATION_FAILED));
    }

    @Test
    void 숨긴_털_유형은_품종_기본값으로_넣지_못한다() {
        // 숨긴 털 유형은 is_active = 1 조건에 걸리지 않아 0건 (PR #256 리뷰)
        when(jdbc.queryForObject(contains("is_active = 1"), eq(Integer.class), eq(9L))).thenReturn(0);

        assertThatThrownBy(() -> service.createBreed(new BreedInput("비숑", 9L, null, null, null, null)))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    assertThat(e.fields()).extracting("field").containsExactly("defaultCoatTypeId");
                });
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void 품종_PATCH는_보낸_칸만_바꾸고_이력을_남긴다() {
        BreedItem before = new BreedItem(1L, "말티즈", 3L, 7, true, "DOG");
        when(jdbc.query(contains("FROM breed WHERE breed_id = ? FOR UPDATE"), any(RowMapper.class), eq(1L)))
                .thenReturn(List.of(before));
        when(changeLog.log(any(), any(), any(), any())).thenReturn(true);
        when(changeLog.currentStaffId()).thenReturn(42L);

        BreedItem after = service.updateBreed(1L, new BreedInput("몰티즈", null, null, null, null, null));

        assertThat(after).isEqualTo(new BreedItem(1L, "몰티즈", 3L, 7, true, "DOG"));
        verify(changeLog).log(eq("BREED"), eq("1"), any(), any());
        verify(jdbc).update(contains("UPDATE breed SET name"), eq("몰티즈"), eq(3L), eq(7), eq(true), eq(42L), eq(1L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void 품종_기본_털_유형은_clearDefaultCoatType으로_비운다() {
        when(jdbc.query(contains("FROM breed WHERE breed_id = ? FOR UPDATE"), any(RowMapper.class), eq(1L)))
                .thenReturn(List.of(new BreedItem(1L, "말티즈", 3L, 7, true, "DOG")));
        when(changeLog.log(any(), any(), any(), any())).thenReturn(true);

        assertThat(service.updateBreed(1L, new BreedInput(null, null, true, null, null, null)).defaultCoatTypeId()).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void 털_유형을_숨기면_그_털_유형을_기본값으로_쓰던_품종의_기본값을_비운다() {
        when(jdbc.query(contains("FROM coat_type WHERE coat_type_id = ? FOR UPDATE"), any(RowMapper.class), eq(4L)))
                .thenReturn(List.of(new CoatTypeItem(4L, "CURLY", "곱슬", 5, 4, true)));
        when(jdbc.query(contains("WHERE default_coat_type_id = ?"), any(RowMapper.class), eq(4L)))
                .thenReturn(List.of(new BreedItem(2L, "푸들", 4L, 2, true, "DOG")));
        when(changeLog.log(any(), any(), any(), any())).thenReturn(true);
        when(changeLog.currentStaffId()).thenReturn(42L);

        service.updateCoatType(4L, new CoatTypeInput(null, null, false));

        verify(changeLog).log(eq("COAT_TYPE"), eq("4"), any(), any());
        verify(changeLog).log(eq("BREED"), eq("2"), any(), any());
        verify(jdbc).update(contains("SET default_coat_type_id = NULL"), eq(42L), eq(2L));
    }

    @Test
    void 순서가_음수면_VALIDATION_FAILED() {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any())).thenReturn(0);
        assertThatThrownBy(() -> service.createBreed(new BreedInput("비숑", null, null, -1, null, null)))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.VALIDATION_FAILED));
    }
}
