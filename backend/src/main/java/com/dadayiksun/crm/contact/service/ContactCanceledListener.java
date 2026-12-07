package com.dadayiksun.crm.contact.service;

import java.util.List;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.dadayiksun.crm.contact.repository.ContactQuery;
import com.dadayiksun.crm.cycle.domain.ContactState;
import com.dadayiksun.crm.cycle.service.ScheduleContactUpdater;
import com.dadayiksun.crm.reservation.domain.ReservationCanceledEvent;
import com.dadayiksun.crm.visit.domain.ServiceType;

/**
 * 예약 취소 → 주기를 '연락 전'으로 (POL-RSV-009, #634 류다연 결정). '예약 취소됨'을 같은 트랜잭션에서 듣는다.
 *
 * <ul>
 *   <li>그 아이 · 서비스(접종이면 예약한 종류)의 열린 주기 중 연락 상태가 '예약함'인 것만 'NONE'으로 되돌린다. 다음 연락일은 넣지 않는다
 *       (노쇼와 달리 보호자가 미리 알린 경우라서). 목록 규칙대로 다시 나온다: 예정일 기준 오늘 · 이번 주 탭,
 *       누락 판정이 이미 있으면 누락 탭 (POL-TGT-007)</li>
 *   <li>같은 서비스(접종이면 같은 종류)로 다른 '예약됨' 예약이 있으면 그대로 둔다 (노쇼와 같은 계산)</li>
 *   <li>주기의 연락 칸은 cycle의 {@link ScheduleContactUpdater}로만 바꾼다 (K17, C12). 연락 기록은 남기지 않는다 (연락이 아니라서)</li>
 * </ul>
 */
@Component
public class ContactCanceledListener {

    private final ContactQuery query;
    private final ScheduleContactUpdater schedules;

    public ContactCanceledListener(ContactQuery query, ScheduleContactUpdater schedules) {
        this.query = query;
        this.schedules = schedules;
    }

    @EventListener
    public void onCanceled(ReservationCanceledEvent event) {
        if (event.stillBooked()) {
            return;
        }
        List<Long> types = event.vaccineTypeIds().stream()
                .filter(t -> !event.rebookedVaccineTypeIds().contains(t)).toList();
        if (event.serviceType() == ServiceType.VACCINE && types.isEmpty()) {
            return;
        }
        for (Long scheduleId : query.bookedOpenScheduleIdsOf(event.petId(), event.serviceType(), types)) {
            schedules.update(scheduleId, ContactState.NONE, 0, null);
        }
    }
}
