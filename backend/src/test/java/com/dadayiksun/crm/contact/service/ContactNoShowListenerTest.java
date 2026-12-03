package com.dadayiksun.crm.contact.service;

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

        listener.onNoShow(new ReservationNoShowMarkedEvent(31L, 12L, "VACCINE", List.of(1L, 4L),
                LocalDate.of(2026, 12, 4)));

        verify(schedules).update(101L, "NONE", 0, LocalDate.of(2026, 12, 5));
        verify(schedules).update(102L, "NONE", 0, LocalDate.of(2026, 12, 5));
    }

    @Test
    void 같은_서비스로_다시_잡힌_예약이_있으면_다시_올리지_않는다() {
        query.noShowSchedules.add(101L);
        listener.onNoShow(new ReservationNoShowMarkedEvent(31L, 12L, "GROOMING", List.of(), LocalDate.of(2026, 12, 4),
                true));
        verifyNoInteractions(schedules);
    }

    @Test
    void 열린_주기가_없으면_아무것도_바꾸지_않는다() {
        listener.onNoShow(new ReservationNoShowMarkedEvent(31L, 12L, "GROOMING", List.of(), LocalDate.of(2026, 12, 4)));
        verifyNoInteractions(schedules);
    }
}
