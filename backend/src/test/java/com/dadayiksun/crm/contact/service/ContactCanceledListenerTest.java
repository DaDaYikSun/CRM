package com.dadayiksun.crm.contact.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.contact.ContactFakes;
import com.dadayiksun.crm.cycle.domain.ContactState;
import com.dadayiksun.crm.cycle.service.ScheduleContactUpdater;
import com.dadayiksun.crm.reservation.domain.ReservationCanceledEvent;
import com.dadayiksun.crm.visit.domain.ServiceType;

/** 예약 취소 → '예약함' 주기를 '연락 전'으로 (POL-RSV-009, #634) */
class ContactCanceledListenerTest {

    private final ContactFakes.Query query = new ContactFakes.Query();
    private final ScheduleContactUpdater schedules = mock(ScheduleContactUpdater.class);
    private final ContactCanceledListener listener = new ContactCanceledListener(query, schedules);

    @Test
    void 예약함_주기를_연락_전으로_돌리고_다음_연락일은_넣지_않는다() {
        query.bookedSchedules.add(101L);

        listener.onCanceled(new ReservationCanceledEvent(31L, 12L, ServiceType.GROOMING, List.of(), false, List.of()));

        verify(schedules).update(101L, ContactState.NONE, 0, null);
    }

    @Test
    void 같은_서비스로_다른_예약이_있으면_그대로_둔다() {
        query.bookedSchedules.add(101L);
        listener.onCanceled(new ReservationCanceledEvent(31L, 12L, ServiceType.GROOMING, List.of(), true, List.of()));
        verifyNoInteractions(schedules);
    }

    @Test
    void 접종은_다른_예약에_없는_종류만_돌린다() {
        query.bookedSchedules.add(101L);
        listener.onCanceled(new ReservationCanceledEvent(31L, 12L, ServiceType.VACCINE, List.of(1L, 4L), false, List.of(4L)));
        assertThat(query.askedCanceledTypes).containsExactly(1L);
        verify(schedules).update(101L, ContactState.NONE, 0, null);
    }

    @Test
    void 접종_종류가_모두_다른_예약에_있으면_아무것도_바꾸지_않는다() {
        query.bookedSchedules.add(101L);
        listener.onCanceled(new ReservationCanceledEvent(31L, 12L, ServiceType.VACCINE, List.of(1L), false, List.of(1L)));
        verifyNoInteractions(schedules);
    }
}
