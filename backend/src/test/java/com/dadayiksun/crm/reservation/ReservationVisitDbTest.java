package com.dadayiksun.crm.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.support.RealDbTest;
import com.dadayiksun.crm.visit.dto.RecordVisitRequest;
import com.dadayiksun.crm.visit.service.VisitService;

/**
 * 실제 방문 저장 → '방문 기록됨' → 예약 '방문함' (#435, POL-RSV-012 · 016). 예약 행은 검사 없이 오늘 날짜로 바로 넣는다
 * (방문은 오늘 이전만 저장되고, 예약은 지난 시간에 만들 수 없어서).
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class ReservationVisitDbTest extends RealDbTest {

    @Autowired
    private VisitService visits;
    @Autowired
    private KstClock clock;

    private long reservation(long petId, long guardianId, String service, long staff) {
        return insert("""
                INSERT INTO reservation (pet_id, guardian_id, service_type, reserved_on, start_time, end_time, created_by)
                VALUES (?, ?, ?, ?, '10:00', '11:00', ?)
                """, petId, guardianId, service, clock.today(), staff);
    }

    private Map<String, Object> row(long reservationId) {
        return jdbc.queryForMap("SELECT status, visit_id FROM reservation WHERE reservation_id = ?", reservationId);
    }

    @Test
    void 미용_방문을_기록하면_오늘_미용_예약이_방문함이_되고_방문을_잇는다() {
        long desk = staff("데스크가");
        long g = guardian(desk, "OK");
        long p = pet(g, "보리", desk);
        long r = reservation(p, g, "GROOMING", desk);

        long visitId = tx().execute(s -> visits.record(p, new RecordVisitRequest("GROOMING", null, clock.today(), null),
                new CurrentStaff(desk, Role.DESK)));

        assertThat(row(r)).containsEntry("status", "VISITED");
        assertThat(((Number) row(r).get("visit_id")).longValue()).isEqualTo(visitId);
    }

    @Test
    void 접종은_예약한_종류를_기록해야_방문함이고_다른_종류면_그대로() {
        long desk = staff("데스크나");
        long g = guardian(desk, "OK");
        long p = pet(g, "초코", desk);
        long r = reservation(p, g, "VACCINE", desk);
        Long[] types = jdbc.queryForList("SELECT vaccine_type_id FROM vaccine_type WHERE is_active = 1 "
                + "ORDER BY vaccine_type_id LIMIT 2", Long.class).toArray(Long[]::new);
        jdbc.update("INSERT INTO reservation_vaccine_type (reservation_id, vaccine_type_id) VALUES (?, ?)", r, types[0]);

        // 예약하지 않은 종류 → 그대로 예약됨
        tx().execute(s -> visits.record(p, new RecordVisitRequest("VACCINE", types[1], clock.today(), null),
                new CurrentStaff(desk, Role.DESK)));
        assertThat(row(r)).containsEntry("status", "BOOKED");

        // 예약한 종류 → 방문함 (POL-RSV-016)
        tx().execute(s -> visits.record(p, new RecordVisitRequest("VACCINE", types[0], clock.today(), null),
                new CurrentStaff(desk, Role.DESK)));
        assertThat(row(r)).containsEntry("status", "VISITED");
    }
}
