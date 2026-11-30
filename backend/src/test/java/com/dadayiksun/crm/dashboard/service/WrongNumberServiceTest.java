package com.dadayiksun.crm.dashboard.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.response.PageResponse;
import com.dadayiksun.crm.dashboard.dto.WrongNumberItem;
import com.dadayiksun.crm.dashboard.repository.WrongNumberQuery;

/** 번호 오류 보호자 모음 (FR-DASH-004, API 설계 3-8): 20개씩, 0건, 마지막 뒤 빈 목록 (API 설계 1-3, K16 ⑥). */
class WrongNumberServiceTest {

    private WrongNumberQuery query;
    private WrongNumberService service;

    @BeforeEach
    void setUp() {
        query = mock(WrongNumberQuery.class);
        service = new WrongNumberService(query);
    }

    private static List<WrongNumberItem> items(int from, int n) {
        List<WrongNumberItem> list = new ArrayList<>();
        for (int i = from; i < from + n; i++) {
            list.add(new WrongNumberItem((long) i, "보호자" + i, "0000", LocalDate.of(2025, 3, 2)));
        }
        return list;
    }

    @Test
    void 번호_오류_보호자가_없으면_빈_목록과_total_0() {
        when(query.count()).thenReturn(0L);

        PageResponse<WrongNumberItem> page = service.list(null);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isZero();
        assertThat(page.page()).isEqualTo(1);
        verify(query, never()).find(anyInt(), anyLong());
    }

    @Test
    void 둘째_페이지는_20개_뒤부터() {
        when(query.count()).thenReturn(21L);
        when(query.find(20, 20L)).thenReturn(items(21, 1));

        PageResponse<WrongNumberItem> page = service.list("2");

        assertThat(page.items()).extracting(WrongNumberItem::guardianId).containsExactly(21L);
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.total()).isEqualTo(21);
    }

    @Test
    void 마지막_페이지보다_뒤면_오류_없이_빈_목록과_total() {
        when(query.count()).thenReturn(21L);

        PageResponse<WrongNumberItem> page = service.list("3");

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isEqualTo(21);
        verify(query, never()).find(anyInt(), anyLong());
    }

    @Test
    void page가_숫자가_아니거나_1보다_작으면_400() {
        assertThatThrownBy(() -> service.list("0")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.list("x")).isInstanceOf(ApiException.class);
    }
}
