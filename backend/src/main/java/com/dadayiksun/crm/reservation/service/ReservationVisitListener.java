package com.dadayiksun.crm.reservation.service;

import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.dadayiksun.crm.reservation.repository.ReservationRepository;
import com.dadayiksun.crm.visit.domain.VisitRecordedEvent;

/**
 * 방문 기록 → 예약 '방문함' (#435, FR-RSV-006, POL-RSV-012 · 016, API 설계 3-5 · 4-1). '방문 기록됨'을 같은 트랜잭션에서 듣는다.
 *
 * <ul>
 *   <li>같은 아이 · 같은 서비스 · 방문일과 같은 날의 '예약됨' 예약을 '방문함'으로, visit_id = 이 방문. 접종이면 그 종류를 예약한 것만</li>
 *   <li>접종 예약은 고른 종류 중 하나라도 기록하면 '방문함'이다. 이미 '방문함'이면 다음 종류 방문은 아무것도 바꾸지 않는다
 *       (visit_id는 처음 기록한 방문, DB 설계 4-15). 맞지 않은 종류의 예정은 cycle이 그대로 둔다</li>
 *   <li>예약이 없으면 아무것도 하지 않는다. 예약 없이 온 아이도 방문은 지금처럼 저장된다</li>
 *   <li>예약 행은 이 도메인만 쓴다 (K17). visit은 읽기만 한다. 여기서 실패하면 방문 저장도 되돌아간다 (같은 트랜잭션, K13)</li>
 * </ul>
 */
@Component
public class ReservationVisitListener {

    /** cycle(0) · contact 전환(1) 뒤. 둘과 서로 기대지 않는다 */
    public static final int ORDER = 2;

    private final ReservationRepository reservations;

    public ReservationVisitListener(ReservationRepository reservations) {
        this.reservations = reservations;
    }

    @EventListener
    @Order(ORDER)
    public void onVisitRecorded(VisitRecordedEvent event) {
        reservations.visit(event.visitId())
                .flatMap(v -> reservations.lockBookedForVisit(v.petId(), v.serviceType(), v.vaccineTypeId(), v.visitDate()))
                .ifPresent(reservationId -> reservations.markVisited(reservationId, event.visitId()));
    }
}
