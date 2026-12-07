package com.dadayiksun.crm.reservation.service;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.dadayiksun.crm.auth.domain.StaffDeactivatedEvent;
import com.dadayiksun.crm.auth.domain.StaffDeactivatingEvent;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.customer.domain.PetProfileChangedEvent;
import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.reservation.repository.ReservationRepository;

/**
 * 무지개다리 · 미용사 비활성화 때 남은 예약 정리 (FR-RSV-011, POL-RSV-019 · 020, #633). 내는 쪽 트랜잭션에서 듣는다.
 *
 * <ul>
 *   <li>'프로필 바뀜'에서 아이가 무지개다리면 그 아이의 '예약됨' 예약을 모두 '취소'로. 되돌려도 되살리지 않는다 (POL-END-004):
 *       되돌리기도 같은 이벤트를 내지만 그때 아이는 ACTIVE라 아무것도 하지 않는다. 무지개다리 아이의 주기는 cycle이 정리해,
 *       연락 상태를 되돌리는 '예약 취소됨'은 내지 않는다</li>
 *   <li>'직원 비활성화 직전'에 예약 쓰기 잠금을 잡고, '직원 비활성화됨'이면 그 직원이 맡은 '예약됨' 예약을 담당 미정으로</li>
 *   <li>예약은 reservation만 쓴다 (K17). customer · auth는 이 리스너를 모른다</li>
 * </ul>
 */
@Component
public class ReservationCleanupListener {

    private final ReservationRepository reservations;
    private final KstClock clock;

    public ReservationCleanupListener(ReservationRepository reservations, KstClock clock) {
        this.reservations = reservations;
        this.clock = clock;
    }

    @EventListener
    public void onPetProfileChanged(PetProfileChangedEvent event) {
        boolean rainbow = reservations.pet(event.petId()).map(p -> p.status() == PetStatus.RAINBOW).orElse(false);
        if (rainbow) {
            reservations.cancelBookedOfPet(event.petId(), clock.now());
        }
    }

    /**
     * 직원 행을 바꾸기 전: 예약 만들기 · 고치기와 같은 쓰기 잠금(설정 행)을 먼저 잡는다. 그쪽이 활성 검사를 통과한 뒤 비활성화가 끼어들어도,
     * 잠금을 기다렸다 그 예약까지 담당 미정으로 바꾼다. 비활성화가 먼저 잠그면 그쪽은 커밋 뒤 활성 검사에서 막힌다 (PR #654 리뷰).
     * 직원 행보다 먼저라 예약 저장(설정 행 → 직원 행)과 같은 순서다 (PR #654 이종민 리뷰)
     */
    @EventListener
    public void onStaffDeactivating(StaffDeactivatingEvent event) {
        reservations.lockReservationWrites();
    }

    /**
     * 직원 행을 바꾼 뒤: 맡은 남은 예약을 담당 미정으로. 예약 행은 직원 행 다음에 잡는다: 방문 저장(직원 행 외래 키 → 예약 행)과
     * 반대 순서로 잡으면 서로 기다려 교착한다 (PR #654 CodeRabbit 리뷰)
     */
    @EventListener
    public void onStaffDeactivated(StaffDeactivatedEvent event) {
        reservations.unassignGroomer(event.staffId(), clock.today());
    }
}
