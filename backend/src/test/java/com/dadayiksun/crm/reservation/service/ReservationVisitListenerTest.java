package com.dadayiksun.crm.reservation.service;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.reservation.repository.ReservationRepository;
import com.dadayiksun.crm.visit.domain.VisitRecordedEvent;

/** 방문 기록 → 예약 '방문함' (#435, POL-RSV-012 · 016) */
class ReservationVisitListenerTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 4);
    private final ReservationRepository repo = mock(ReservationRepository.class);
    private final ReservationVisitListener listener = new ReservationVisitListener(repo);

    @Test
    void 같은_날_같은_서비스_예약됨이_있으면_방문함으로_잇는다() {
        when(repo.visit(90L)).thenReturn(Optional.of(new ReservationRepository.VisitInfo(12L, "VACCINE", 4L, DAY)));
        when(repo.lockBookedForVisit(12L, "VACCINE", 4L, DAY)).thenReturn(Optional.of(31L));

        listener.onVisitRecorded(new VisitRecordedEvent(90L));

        verify(repo).markVisited(31L, 90L);
    }

    @Test
    void 예약이_없으면_아무것도_바꾸지_않는다() {
        when(repo.visit(91L)).thenReturn(Optional.of(new ReservationRepository.VisitInfo(12L, "GROOMING", null, DAY)));
        when(repo.lockBookedForVisit(12L, "GROOMING", null, DAY)).thenReturn(Optional.empty());

        listener.onVisitRecorded(new VisitRecordedEvent(91L));

        verify(repo, never()).markVisited(anyLong(), anyLong());
    }
}
