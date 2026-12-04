package com.dadayiksun.crm.dashboard.domain;

import java.time.LocalDate;

/**
 * 고객 그룹 · 누락 위험 기준 (FR-DASH-006, 정책 2-9 [제안] 이종민 승인, #332). 모두 고정값이라 이름 붙은 상수 한 곳에 둔다.
 * 날짜는 한국 날짜 기준이다 (호출하는 쪽이 {@code KstClock.today()}를 넘김).
 */
public final class CustomerGroupRules {

    /** POL 2-9 단골: 마지막 방문이 이 개월 수 안 */
    public static final int LOYAL_RECENT_MONTHS = 6;
    /** POL 2-9 일반 · 휴면: 방문 횟수를 세는 최근 개월 수 */
    public static final int WINDOW_MONTHS = 12;
    /** POL 2-9 단골: 최근 12개월 방문 이 횟수 이상 */
    public static final int LOYAL_MIN_VISITS = 3;
    /** 누락 위험 아이 목록에 한 번에 주는 최대 수 (화면 설계 결정, 정책 값 아님, #612) */
    public static final int AT_RISK_LIST_LIMIT = 10;

    /** 이 날짜 이후(같은 날 포함)의 방문이 '마지막 방문이 6개월 안' */
    public static LocalDate loyalRecentFrom(LocalDate today) {
        return today.minusMonths(LOYAL_RECENT_MONTHS);
    }

    /** 이 날짜 이후(같은 날 포함)의 방문을 '최근 12개월 방문'으로 센다 */
    public static LocalDate windowFrom(LocalDate today) {
        return today.minusMonths(WINDOW_MONTHS);
    }

    private CustomerGroupRules() {
    }
}
