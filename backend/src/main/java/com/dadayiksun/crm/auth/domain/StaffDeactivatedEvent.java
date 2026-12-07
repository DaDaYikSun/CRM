package com.dadayiksun.crm.auth.domain;

/**
 * '직원 비활성화됨' 이벤트 (FR-ADM-001, POL-ACC-004, #633). 비활성화하는 트랜잭션에서 직원 행을 바꾼 뒤에 낸다.
 * 그 전에 {@link StaffDeactivatingEvent}로 먼저 잡을 잠금을 잡았다 (PR #654 리뷰). 같은 트랜잭션이라 비활성화가 실패하면 함께 되돌아간다.
 * reservation이 듣고 그 미용사의 남은 예약을 담당 미정으로 돌린다 (POL-RSV-020). auth는 듣는 쪽을 모른다.
 */
public record StaffDeactivatedEvent(long staffId) {
}
