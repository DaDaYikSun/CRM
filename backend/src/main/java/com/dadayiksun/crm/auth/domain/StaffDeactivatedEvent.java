package com.dadayiksun.crm.auth.domain;

/**
 * '직원 비활성화됨' 이벤트 (FR-ADM-001, POL-ACC-004, #633). 비활성화하는 트랜잭션에서, 직원 행을 바꾸기 직전에 낸다:
 * 듣는 쪽이 잡는 잠금이 직원 행 잠금보다 먼저여야 예약 저장과 교착하지 않는다 (PR #654 리뷰). 같은 트랜잭션이라 비활성화가
 * 실패하면 함께 되돌아간다. reservation이 듣고 그 미용사의 남은 예약을 담당 미정으로 돌린다 (POL-RSV-020). auth는 듣는 쪽을 모른다.
 */
public record StaffDeactivatedEvent(long staffId) {
}
