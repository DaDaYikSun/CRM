package com.dadayiksun.crm.auth.domain;

/**
 * '직원 비활성화 직전' 이벤트 (FR-ADM-001, POL-ACC-004, #633). 비활성화하는 트랜잭션에서 직원 행을 바꾸기 바로 전에 낸다.
 * 듣는 쪽은 직원 행보다 먼저 잡아야 하는 잠금만 잡는다 (reservation: 예약 쓰기 잠금). 잠금 순서는 설정 행 → 직원 행 → 예약 행:
 * 예약 저장(설정 행 → 직원 행 외래 키)과도, 방문 저장(직원 행 외래 키 → 예약 행)과도 교착하지 않는다 (PR #654 리뷰).
 * 예약 정리는 직원 행을 바꾼 뒤의 {@link StaffDeactivatedEvent}에서 한다. auth는 듣는 쪽을 모른다.
 */
public record StaffDeactivatingEvent(long staffId) {
}
