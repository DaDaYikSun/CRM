package com.dadayiksun.crm.common.web;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;

import java.util.List;

/**
 * 목록 페이지 규칙 (K16 ⑥, API 설계 1-3).
 * 한 번에 10개가 기본이고 (NFR-PERF-002, 2026-12-04 류다연 결정 #549), 요청에서 size는 받지 않는다. 화면이 정한 크기가 따로 있으면 서버 코드가 {@link #withSize}로 정한다
 * (고객관리 목록 10개, #463). page는 1부터, 없으면 1.
 * 1보다 작거나 숫자가 아니면 400 VALIDATION_FAILED. 마지막보다 크면 오류 없이 빈 items와 total.
 *
 * <p>쓰는 법: {@code PageQuery q = PageQuery.parse(pageParam); long total = count(); 
 * List<T> items = q.isBeyond(total) ? List.of() : find(q.limit(), q.offset());}
 * Controller에서 page를 String으로 받아 넘긴다 (숫자가 아닌 값도 이 규칙으로 막기 위해서).
 */
public record PageQuery(int page, int size) {

    public static final int SIZE = 10;
    /** 고객관리 목록(연락 대상 탭 · 전체 탭)의 한 쪽 크기 (NFR-PERF-002, 2026-12-02 류다연 결정 #463, 고정값) */
    public static final int CUSTOMER_LIST_SIZE = 10;

    public PageQuery(int page) {
        this(page, SIZE);
    }

    /** 같은 쪽, 다른 한 쪽 크기. 요청 값이 아니라 서버가 정한 상수만 넘긴다 */
    public PageQuery withSize(int size) {
        return new PageQuery(page, size);
    }

    public static PageQuery parse(String raw) {
        if (raw == null || raw.isBlank()) { // 빈 ?page=도 1쪽 (팀 결정 K25 ③, #331)
            return new PageQuery(1);
        }
        int page;
        try {
            page = Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw invalid();
        }
        if (page < 1) {
            throw invalid();
        }
        return new PageQuery(page);
    }

    public int limit() {
        return size;
    }

    public long offset() {
        return (long) (page - 1) * size;
    }

    /** 이 페이지가 마지막 페이지보다 뒤면 true. 이때는 쿼리를 하지 않고 빈 items를 준다. */
    public boolean isBeyond(long total) {
        return offset() >= total;
    }

    private static ApiException invalid() {
        String message = ErrorCode.VALIDATION_FALLBACK_MESSAGE;
        return new ApiException(ErrorCode.VALIDATION_FAILED, message,
                List.of(new ErrorResponse.FieldError("page", message)));
    }
}
