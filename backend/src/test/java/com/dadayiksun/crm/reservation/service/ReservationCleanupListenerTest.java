package com.dadayiksun.crm.reservation.service;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

import com.dadayiksun.crm.auth.domain.StaffDeactivatedEvent;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.customer.domain.PetProfileChangedEvent;
import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.reservation.repository.ReservationRepository;

/** 무지개다리 · 미용사 비활성화 때 남은 예약 정리 (FR-RSV-011, POL-RSV-019 · 020, #633) */
class ReservationCleanupListenerTest {

    private final ReservationRepository repo = mock(ReservationRepository.class);
    private final KstClock clock = new KstClock(Clock.fixed(Instant.parse("2026-12-03T00:00:00Z"), ZoneId.of("UTC")));
    private final ReservationCleanupListener listener = new ReservationCleanupListener(repo, clock);

    @Test
    void 무지개다리가_된_아이의_예약됨_예약을_취소한다() {
        when(repo.pet(12L)).thenReturn(Optional.of(new ReservationRepository.PetInfo(7L, PetStatus.RAINBOW, "LONG")));
        listener.onPetProfileChanged(new PetProfileChangedEvent(12L));
        verify(repo).cancelBookedOfPet(eq(12L), eq(LocalDateTime.of(2026, 12, 3, 9, 0))); // 한국 시간
    }

    @Test
    void 활성_아이의_프로필_변경이나_되돌리기에는_예약을_건드리지_않는다() {
        when(repo.pet(12L)).thenReturn(Optional.of(new ReservationRepository.PetInfo(7L, PetStatus.ACTIVE, "LONG")));
        listener.onPetProfileChanged(new PetProfileChangedEvent(12L));
        verify(repo, never()).cancelBookedOfPet(anyLong(), ArgumentMatchers.any());
    }

    @Test
    void 비활성화한_직원의_예약됨_예약을_담당_미정으로() {
        listener.onStaffDeactivated(new StaffDeactivatedEvent(5L));
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(repo);
        order.verify(repo).lockReservationWrites(); // 예약 만들기 · 고치기와 같은 잠금 먼저 (PR #654 리뷰)
        order.verify(repo).unassignGroomer(5L, java.time.LocalDate.of(2026, 12, 3));
    }
}
