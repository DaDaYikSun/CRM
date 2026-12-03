package com.dadayiksun.crm.target.domain;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;

import com.dadayiksun.crm.target.domain.TargetCandidate.ContactState;

/**
 * 탭마다 목록에 넣을지 정한다. 조건은 정책 2-4(POL-TGT-001~010)와 DB 설계 5-2 그대로다. 새로 정하지 않는다.
 *
 * <ul>
 *   <li>늘 빠짐: 무지개다리(002), 같은 집 보류 중(003, {@code contact_hold_until}이 오늘 이후 · 당일), '연락 원치 않음'(004)</li>
 *   <li>연락 결과로 빠짐: 다음 연락 예정일 전(005 · 006), 예약함(007) · 거절(008) · 다른 병원(009) · 2일차 마침(006 CLOSED)</li>
 *   <li>오늘 · 이번 주 탭: 누락 판정이 없는 주기만 (#152 결정: 누락된 주기는 누락 탭에만). 오늘 결과를 남긴 줄은
 *       연락 결과로 빠지더라도 그날은 남아 아래에 둔다 (010)</li>
 *   <li>누락 탭: 저장된 판정({@code missed_at})이 있는 주기만, 날짜로 다시 계산하지 않는다 (T13). 위 제외 조건을 같이 걸되
 *       예약함은 누락 판정이 저장되면 다시 나온다 (007, #152 결정)</li>
 * </ul>
 */
public final class TargetRules {

    /** 이번 주기 동안 목록에서 빠지는 연락 결과 (DB 설계 5-2) */
    private static final Set<ContactState> CLOSED_FOR_CYCLE =
            EnumSet.of(ContactState.BOOKED, ContactState.REFUSED, ContactState.OTHER_HOSPITAL, ContactState.CLOSED);

    private TargetRules() {
    }

    public static boolean belongs(TargetCandidate c, TargetTab tab, LocalDate today, LocalDate weekEnd) {
        if (excludedAlways(c, today)) {
            return false;
        }
        // 예정일이 이번 주 뒤인 줄은 노쇼 뒤 다시 연락으로만 목록에 온다. 그 줄에 오늘 결과를 남겨 다시 연락 조건이 풀려도
        // 그날은 남긴다 (POL-TGT-010, PR #461 · #466 CodeRabbit 리뷰)
        boolean requeued = requeuedAfterNoShow(c, today, weekEnd)
                || (c.processedToday() && c.dueDate().isAfter(weekEnd));
        return switch (tab) {
            case TODAY -> (requeued || (!c.missed() && !c.dueDate().isAfter(today)))
                    && (c.processedToday() || !excludedByContact(c, today));
            case WEEK -> (requeued || (!c.missed() && !c.dueDate().isAfter(weekEnd)))
                    && (c.processedToday() || !excludedByContact(c, today));
            // 오늘 결과를 남긴 누락 줄은 다음 연락일을 기다리더라도 그날은 남긴다 (POL-TGT-010). 노쇼 뒤 다시 올라온 누락 줄을
            // 오늘 처리하면 다시 연락 조건이 풀려 오늘 탭에서 빠지는데, 그날은 여기서 보인다 (PR #481 · #487 CodeRabbit 리뷰)
            case MISSED -> c.missed() && !requeued && (c.processedToday() || !waitingNextContact(c, today))
                    && (c.contactState() == ContactState.BOOKED || !CLOSED_FOR_CYCLE.contains(c.contactState()));
            // '처리됨' 탭 (FR-TGT-005, #440): 세 탭 중 어디든 들어가고 오늘 결과를 남긴 항목
            case DONE -> c.processedToday() && (belongs(c, TargetTab.TODAY, today, weekEnd)
                    || belongs(c, TargetTab.WEEK, today, weekEnd) || belongs(c, TargetTab.MISSED, today, weekEnd));
        };
    }

    /** POL-TGT-002 · 003 · 004 */
    static boolean excludedAlways(TargetCandidate c, LocalDate today) {
        return !c.petActive()
                || (c.contactHoldUntil() != null && !c.contactHoldUntil().isBefore(today))
                || c.tagNoContact();
    }

    /** POL-TGT-005 ~ 009 */
    static boolean excludedByContact(TargetCandidate c, LocalDate today) {
        return waitingNextContact(c, today) || CLOSED_FOR_CYCLE.contains(c.contactState());
    }

    /**
     * 노쇼 뒤 다시 연락할 주기 (POL-RSV-010, POL-TGT-007의 예외, #436). 노쇼 표시가 연락 상태 NONE과 다음 연락일을 함께 남긴다
     * (이 조합은 그때만 생긴다). 다음 연락일이 되면 예정일이 아직 멀어도, 누락 판정이 있어도 오늘 탭에 나온다
     * (PR #461 CodeRabbit 리뷰). 누락 판정({@code missed_at})은 지표가 읽으므로 지우지 않고, 그동안 누락 탭에서만 뺀다.
     * 거기서 '전화 안 받음'을 남기면 NO_ANSWER가 되는데, 예정일이 이번 주 뒤면 다른 길로는 목록에 못 오므로 계속 이 길로
     * 다음 날 올린다 (POL-TGT-006, PR #466 CodeRabbit 리뷰). 예정일이 이번 주 안이면 원래 규칙 그대로다
     */
    static boolean requeuedAfterNoShow(TargetCandidate c, LocalDate today, LocalDate weekEnd) {
        if (c.nextContactDate() == null || c.nextContactDate().isAfter(today)) {
            return false;
        }
        return c.contactState() == ContactState.NONE
                || (c.contactState() == ContactState.NO_ANSWER && c.dueDate().isAfter(weekEnd));
    }

    /** 다음 연락 예정일이 오늘 뒤면 그날까지 빠진다 (당일이면 다시 올라옴) */
    private static boolean waitingNextContact(TargetCandidate c, LocalDate today) {
        return c.nextContactDate() != null && c.nextContactDate().isAfter(today);
    }
}
