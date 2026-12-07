package com.dadayiksun.crm.contact.service;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.dadayiksun.crm.contact.repository.ContactQuery;
import com.dadayiksun.crm.cycle.domain.ContactState;
import com.dadayiksun.crm.cycle.service.ScheduleContactUpdater;
import com.dadayiksun.crm.reservation.domain.ReservationBookedEvent;

/**
 * 예약 탭에서 예약을 잡음 → 그 아이 · 서비스의 열린 주기를 '예약함'으로 (PR #461 신아림 리뷰, POL-TGT-007).
 * 연락 패널 '예약함'과 같게 연락 대상에서 빠지고, 노쇼 뒤 다시 올라온 주기(NONE + 다음 연락일)도 여기서 풀린다.
 * 연락 기록은 남기지 않는다(연락이 아니라서): 전환 지표는 연락 기록만 센다. 주기 칸은 cycle의 {@link ScheduleContactUpdater}로만 (K17).
 */
@Component
public class ContactBookedListener {

    private final ContactQuery query;
    private final ScheduleContactUpdater schedules;

    public ContactBookedListener(ContactQuery query, ScheduleContactUpdater schedules) {
        this.query = query;
        this.schedules = schedules;
    }

    @EventListener
    public void onBooked(ReservationBookedEvent event) {
        for (Long scheduleId : query.openScheduleIdsOf(event.petId(), event.serviceType(), event.vaccineTypeIds())) {
            schedules.update(scheduleId, ContactState.BOOKED, 0, null);
        }
    }
}
