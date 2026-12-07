package com.dadayiksun.crm.auth.domain;

/**
 * '직원 비활성화됨' 이벤트 (FR-ADM-001, POL-ACC-004, #633). 비활성화를 저장한 트랜잭션에서 낸다.
 * reservation이 듣고 그 미용사의 남은 예약을 담당 미정으로 돌린다 (POL-RSV-020). auth는 듣는 쪽을 모른다.
 * 직원 행은 JDBC로 써서 이벤트 전 flush가 필요 없다.
 */
public record StaffDeactivatedEvent(long staffId) {
}
