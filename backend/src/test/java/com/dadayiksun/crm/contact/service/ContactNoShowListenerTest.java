package com.dadayiksun.crm.contact.service;

import com.dadayiksun.crm.cycle.domain.ContactState;
import com.dadayiksun.crm.visit.domain.ServiceType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.contact.ContactFakes;
import com.dadayiksun.crm.cycle.service.ScheduleContactUpdater;
import com.dadayiksun.crm.reservation.domain.ReservationNoShowMarkedEvent;

/** 노쇼 → 다음 날 연락 대상 (#436, POL-RSV-010) */
class ContactNoShowListenerTest {

    private final ContactFakes.Query query = new ContactFakes.Query();
    private final ScheduleContactUpdater schedules = mock(ScheduleContactUpdater.class);
    private final ContactNoShowListener listener = new ContactNoShowListener(query, schedules);

    @Test
    void 열린_주기를_연락_상태_NONE과_다음_날로_돌린다() {
        query.noShowSchedules.addAll(List.of(101L, 102L));

        listener.onNoShow(new ReservationNoShowMarkedEvent(31L, 12L, ServiceType.VACCINE, List.of(1L, 4L),
                LocalDate.of(2026, 12, 4)));

        verify(schedules).update(101L, ContactState.NONE, 0, LocalDate.of(2026, 12, 5));
        verify(schedules).update(102L, ContactState.NONE, 0, LocalDate.of(2026, 12, 5));
    }

    @Test
    void 같은_서비스로_다시_잡힌_예약이_있으면_다시_올리지_않는다() {
        query.noShowSchedules.add(101L);
        listener.onNoShow(new ReservationNoShowMarkedEvent(31L, 12L, ServiceType.GROOMING, List.of(), LocalDate.of(2026, 12, 4),
                true, List.of()));
        verifyNoInteractions(schedules);
    }

    @Test
    void 접종은_다시_잡힌_종류만_빼고_다음_날로_올린다() {
        // A(1) · B(4) 노쇼 뒤 B만 다른 예약에 있으면 A 주기만 올린다 (PR #461 · #465 · #466 리뷰)
        query.noShowSchedules.add(101L);
        listener.onNoShow(new ReservationNoShowMarkedEvent(31L, 12L, ServiceType.VACCINE, List.of(1L, 4L), LocalDate.of(2026, 12, 4),
                false, List.of(4L)));
        org.assertj.core.api.Assertions.assertThat(query.askedNoShowTypes).containsExactly(1L);
        verify(schedules).update(101L, ContactState.NONE, 0, LocalDate.of(2026, 12, 5));
    }

    @Test
    void 접종_종류가_모두_다시_잡혔으면_아무것도_바꾸지_않는다() {
        query.noShowSchedules.add(101L);
        listener.onNoShow(new ReservationNoShowMarkedEvent(31L, 12L, ServiceType.VACCINE, List.of(1L), LocalDate.of(2026, 12, 4),
                false, List.of(1L)));
        verifyNoInteractions(schedules);
    }

    @Test
    void 열린_주기가_없으면_아무것도_바꾸지_않는다() {
        listener.onNoShow(new ReservationNoShowMarkedEvent(31L, 12L, ServiceType.GROOMING, List.of(), LocalDate.of(2026, 12, 4)));
        verifyNoInteractions(schedules);
    }
}
