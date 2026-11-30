package com.dadayiksun.crm.dashboard.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.response.PageResponse;
import com.dadayiksun.crm.common.web.PageQuery;
import com.dadayiksun.crm.dashboard.dto.WrongNumberItem;
import com.dadayiksun.crm.dashboard.repository.WrongNumberQuery;

/**
 * S-02 ④ 번호 오류 보호자 모음 (FR-DASH-004, C22, API 설계 3-8). 20개씩 (API 설계 1-3, K16 ⑥).
 * 마지막 페이지보다 뒤면 쿼리하지 않고 빈 목록과 total을 준다.
 */
@Service
@Transactional(readOnly = true)
public class WrongNumberService {

    private final WrongNumberQuery query;

    public WrongNumberService(WrongNumberQuery query) {
        this.query = query;
    }

    public PageResponse<WrongNumberItem> list(String pageRaw) {
        PageQuery page = PageQuery.parse(pageRaw);
        long total = query.count();
        List<WrongNumberItem> items = page.isBeyond(total) ? List.of() : query.find(page.limit(), page.offset());
        return PageResponse.of(items, page, total);
    }
}
