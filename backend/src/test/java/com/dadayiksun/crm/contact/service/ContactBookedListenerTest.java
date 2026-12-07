package com.dadayiksun.crm.contact.service;

import com.dadayiksun.crm.cycle.domain.ContactState;
import com.dadayiksun.crm.cycle.domain.ServiceType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.contact.ContactFakes;
import com.dadayiksun.crm.cycle.service.ScheduleContactUpdater;
import com.dadayiksun.crm.reservation.domain.ReservationBookedEvent;

/** 예약 탭에서 잡은 예약 → 그 아이 · 서비스의 열린 주기를 '예약함'으로 (PR #461 신아림 리뷰) */
class ContactBookedListenerTest {

    private final ContactFakes.Query query = new ContactFakes.Query();
    private final ScheduleContactUpdater schedules = mock(ScheduleContactUpdater.class);
    private final ContactBookedListener listener = new ContactBookedListener(query, schedules);

    @Test
    void 열린_주기를_예약함으로_두고_다음_연락일을_지운다() {
        query.noShowSchedules.addAll(List.of(101L, 102L));

        listener.onBooked(new ReservationBookedEvent(41L, 12L, ServiceType.VACCINE, List.of(1L)));

        verify(schedules).update(101L, ContactState.BOOKED, 0, null);
        verify(schedules).update(102L, ContactState.BOOKED, 0, null);
    }
}
