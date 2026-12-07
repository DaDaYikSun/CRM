package com.dadayiksun.crm.contact.service;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.dadayiksun.crm.contact.repository.ContactQuery;
import com.dadayiksun.crm.cycle.domain.ContactState;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.cycle.service.ScheduleContactUpdater;
import com.dadayiksun.crm.reservation.domain.ReservationNoShowMarkedEvent;

/**
 * 노쇼 → 다음 날 연락 대상 (#436, FR-RSV-004, POL-RSV-010, DB 설계 5-5, API 설계 4-1). '노쇼 표시됨'을 같은 트랜잭션에서 듣는다.
 *
 * <ul>
 *   <li>그 아이 · 서비스(접종이면 예약한 종류)의 열린 주기를 연락 상태 'NONE', 다음 연락일 = 표시한 날 + 1로 돌린다.
 *       '예약함'(BOOKED)으로 목록에서 빠져 있던 주기가 다음 날 오늘 탭에 다시 나온다 (POL-TGT-007의 예외)</li>
 *   <li>주기의 연락 칸은 연락 저장 때처럼 cycle의 {@link ScheduleContactUpdater}로만 바꾼다 (K17, C12)</li>
 *   <li>열린 주기가 없으면(이미 방문으로 끝남 등) 아무것도 하지 않는다. 여기서 실패하면 노쇼 표시도 되돌아간다</li>
 * </ul>
 */
@Component
public class ContactNoShowListener {

    /** 노쇼 다음 날 다시 연락 대상 (POL-RSV-010, 고정값) */
    static final int NEXT_CONTACT_DAYS = 1;

    private final ContactQuery query;
    private final ScheduleContactUpdater schedules;

    public ContactNoShowListener(ContactQuery query, ScheduleContactUpdater schedules) {
        this.query = query;
        this.schedules = schedules;
    }

    @EventListener
    public void onNoShow(ReservationNoShowMarkedEvent event) {
        if (event.stillBooked()) {
            return; // 같은 서비스로 다시 잡힌 미용 예약이 있다: 주기는 '예약함' 그대로 (PR #461 신아림 리뷰)
        }
        // 접종은 다시 잡힌 종류만 빼고 올린다 (종류마다 주기가 따로, PR #461 · #465 · #466 리뷰)
        java.util.List<Long> types = event.vaccineTypeIds().stream()
                .filter(t -> !event.rebookedVaccineTypeIds().contains(t)).toList();
        if (event.serviceType() == ServiceType.VACCINE && types.isEmpty()) {
            return;
        }
        for (Long scheduleId : query.openScheduleIdsOf(event.petId(), event.serviceType(), types)) {
            schedules.update(scheduleId, ContactState.NONE, 0, event.markedOn().plusDays(NEXT_CONTACT_DAYS));
        }
    }
}
