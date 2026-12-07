package com.dadayiksun.crm.cycle.domain;

/**
 * schedule.contact_state (DB 설계 4-10). 연락 결과 5가지 + NONE(아직 연락 없음) + CLOSED(2일차로 이번 주기 연락 끝, POL-TGT-006).
 * 값은 contact가 C12 {@code ScheduleContactUpdater}로만 바꾼다 (K17).
 */
public enum ContactState {
    NONE, BOOKED, NO_ANSWER, REFUSED, OTHER_HOSPITAL, WRONG_NUMBER, CLOSED
}
