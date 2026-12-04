package com.dadayiksun.crm.dashboard.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.response.PageResponse;
import com.dadayiksun.crm.common.web.PageQuery;
import com.dadayiksun.crm.dashboard.repository.WrongNumberQuery;

/**
 * S-02 ④ 번호 오류 보호자 모음 (FR-DASH-004, C22, API 설계 3-8). 데스크도 본다 [M2].
 * 칸은 화면 설계 SCR-S02-02 ④(보호자 · 번호 뒤 4자리 · 아이 · 번호 오류 기록 날짜 · 직원 · 마지막 확인)대로다 (#170 결정).
 * 한 쪽 10개, 마지막보다 큰 쪽은 빈 목록과 total (K16 ⑥).
 */
@Service
@Transactional(readOnly = true)
public class WrongNumberService {

    private final WrongNumberQuery query;

    public WrongNumberService(WrongNumberQuery query) {
        this.query = query;
    }

    public PageResponse<WrongNumberQuery.Row> list(PageQuery page) {
        long total = query.count();
        return PageResponse.of(page.isBeyond(total) ? List.of() : query.page(page.limit(), page.offset()), page, total);
    }
}
