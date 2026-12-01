package com.dadayiksun.crm.dashboard.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.common.response.PageResponse;
import com.dadayiksun.crm.common.web.PageQuery;
import com.dadayiksun.crm.dashboard.repository.WrongNumberQuery;

/**
 * 번호 오류 보호자 모음 (FR-DASH-004, API 설계 3-8): 20개씩, 0건, 마지막 뒤 빈 목록 (API 설계 1-3, K16 ⑥).
 * PR #306(닫힘)에만 있던 테스트를 지금 코드(PageQuery를 받는 list)에 맞춰 옮겼다 (#325).
 * page 값 검사(숫자 아님 · 1 미만 → 400)는 PageQuery가 한다.
 */
class WrongNumberServiceTest {

    private WrongNumberQuery query;
    private WrongNumberService service;

    @BeforeEach
    void setUp() {
        query = mock(WrongNumberQuery.class);
        service = new WrongNumberService(query);
    }

    private static List<WrongNumberQuery.Row> rows(int from, int n) {
        List<WrongNumberQuery.Row> list = new ArrayList<>();
        for (int i = from; i < from + n; i++) {
            list.add(new WrongNumberQuery.Row(i, "보호자" + i, "0000", LocalDate.of(2025, 3, 2), List.of("보리"),
                    LocalDate.of(2026, 11, 20), "데스크"));
        }
        return list;
    }

    @Test
    void 번호_오류_보호자가_없으면_빈_목록과_total_0이고_목록_쿼리를_하지_않는다() {
        when(query.count()).thenReturn(0L);

        PageResponse<WrongNumberQuery.Row> page = service.list(PageQuery.parse(null));

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isZero();
        assertThat(page.page()).isEqualTo(1);
        verify(query, never()).page(anyInt(), anyLong());
    }

    @Test
    void 첫_페이지는_20개를_앞에서부터() {
        when(query.count()).thenReturn(21L);
        when(query.page(20, 0L)).thenReturn(rows(1, 20));

        PageResponse<WrongNumberQuery.Row> page = service.list(PageQuery.parse("1"));

        assertThat(page.items()).hasSize(20);
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.total()).isEqualTo(21);
    }

    @Test
    void 둘째_페이지는_20개_뒤부터() {
        when(query.count()).thenReturn(21L);
        when(query.page(20, 20L)).thenReturn(rows(21, 1));

        PageResponse<WrongNumberQuery.Row> page = service.list(PageQuery.parse("2"));

        assertThat(page.items()).extracting(WrongNumberQuery.Row::guardianId).containsExactly(21L);
        assertThat(page.page()).isEqualTo(2);
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.total()).isEqualTo(21);
    }

    @Test
    void 마지막_페이지보다_뒤면_오류_없이_빈_목록과_total() {
        when(query.count()).thenReturn(21L);

        PageResponse<WrongNumberQuery.Row> page = service.list(PageQuery.parse("3"));

        assertThat(page.items()).isEmpty();
        assertThat(page.page()).isEqualTo(3);
        assertThat(page.total()).isEqualTo(21);
        verify(query, never()).page(anyInt(), anyLong());
    }
}
