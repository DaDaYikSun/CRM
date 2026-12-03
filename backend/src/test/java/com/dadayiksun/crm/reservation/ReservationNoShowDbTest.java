package com.dadayiksun.crm.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.reservation.repository.ReservationRepository;
import com.dadayiksun.crm.reservation.service.ReservationService;
import com.dadayiksun.crm.support.RealDbTest;

/**
 * 노쇼 표시 → '노쇼 표시됨' → contact가 cycle 인터페이스로 열린 주기를 다음 날 연락 대상으로 (#436, POL-RSV-010, DB 설계 5-5).
 * 실제 MySQL과 실제 리스너로 한 트랜잭션에서 본다.
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class ReservationNoShowDbTest extends RealDbTest {

    @Autowired
    private ReservationService service;
    @Autowired
    private KstClock clock;
    @Autowired
    private ReservationRepository repo;

    @Test
    void 노쇼로_표시하면_예약은_노쇼가_되고_예약함이던_미용_주기는_다음_날_연락_대상으로_돌아온다() {
        long desk = staff("데스크가");
        long g = guardian(desk, "OK");
        long p = pet(g, "보리", desk);
        LocalDate today = clock.today();
        long schedule = groomingSchedule(p, today.minusDays(1));
        // '예약함'으로 목록에서 빠져 있던 주기 (POL-TGT-007)
        jdbc.update("UPDATE schedule SET contact_state = 'BOOKED' WHERE schedule_id = ?", schedule);
        long r = insert("""
                INSERT INTO reservation (pet_id, guardian_id, service_type, reserved_on, start_time, end_time, created_by)
                VALUES (?, ?, 'GROOMING', ?, '10:00', '11:00', ?)
                """, p, g, today.minusDays(1), desk); // 어제 예약: 시작 + 30분이 늘 지나 있다 (POL-RSV-010)

        LocalDate next = tx().execute(s -> service.markNoShow(r, desk));

        assertThat(next).isEqualTo(today.plusDays(1));
        Map<String, Object> rv = jdbc.queryForMap("SELECT status, no_show_marked_by FROM reservation WHERE reservation_id = ?", r);
        assertThat(rv.get("status")).isEqualTo("NO_SHOW");
        assertThat(((Number) rv.get("no_show_marked_by")).longValue()).isEqualTo(desk);
        Map<String, Object> s = jdbc.queryForMap(
                "SELECT contact_state, next_contact_date FROM schedule WHERE schedule_id = ?", schedule);
        assertThat(s.get("contact_state")).isEqualTo("NONE");
        assertThat(((Date) s.get("next_contact_date")).toLocalDate()).isEqualTo(today.plusDays(1));
    }

    @Test
    void 보호자의_노쇼_수는_그_보호자의_노쇼_예약만_센다() {
        long desk = staff("데스크나");
        long g = guardian(desk, "OK");
        long other = guardian(desk, "OK");
        long p = pet(g, "보리", desk);
        long q = pet(other, "콩이", desk);
        LocalDate day = clock.today().minusDays(3);
        for (String status : new String[] {"NO_SHOW", "NO_SHOW", "BOOKED", "CANCELED"}) {
            insert("""
                    INSERT INTO reservation (pet_id, guardian_id, service_type, reserved_on, start_time, end_time, status, created_by)
                    VALUES (?, ?, 'GROOMING', ?, '10:00', '11:00', ?, ?)
                    """, p, g, day, status, desk);
        }
        insert("""
                INSERT INTO reservation (pet_id, guardian_id, service_type, reserved_on, start_time, end_time, status, created_by)
                VALUES (?, ?, 'GROOMING', ?, '10:00', '11:00', 'NO_SHOW', ?)
                """, q, other, day, desk);

        assertThat(service.noShowCount(g)).isEqualTo(2);
        assertThat(service.noShowCount(other)).isEqualTo(1);
    }

    @Test
    void 전날_안내_대상은_예약됨_수신동의_미발송_전날_이전_예약만이고_보낸_표시를_남긴다() {
        long desk = staff("데스크다");
        long g = guardian(desk, "OK");
        long off = guardian(desk, "OK");
        jdbc.update("UPDATE guardian SET sms_agreed = 1 WHERE guardian_id = ?", g);
        jdbc.update("UPDATE guardian SET sms_agreed = 0 WHERE guardian_id = ?", off);
        long p = pet(g, "보리", desk);
        long q = pet(off, "콩이", desk);
        LocalDate day = clock.today().plusDays(1);
        String sql = """
                INSERT INTO reservation (pet_id, guardian_id, service_type, reserved_on, start_time, end_time, status, created_by)
                VALUES (?, ?, 'GROOMING', ?, '10:00', '11:00', ?, ?)
                """;
        long ok = insert(sql, p, g, day, "BOOKED", desk);
        insert(sql, p, g, day, "CANCELED", desk);
        insert(sql, q, off, day, "BOOKED", desk);

        var future = clock.now().plusHours(1);
        assertThat(repo.findReminderTargets(day, future)).extracting(ReservationRepository.ReminderTarget::reservationId)
                .containsExactly(ok);
        assertThat(repo.findReminderTargets(day, clock.now().minusHours(1))).isEmpty(); // 기준 시각 뒤에 만든 예약
        assertThat(repo.markReminderSent(ok, clock.now())).isTrue();
        assertThat(repo.markReminderSent(ok, clock.now())).isFalse(); // 두 번째는 잡지 못함
        assertThat(repo.findReminderTargets(day, future)).isEmpty();
        repo.releaseReminder(ok);
        assertThat(repo.findReminderTargets(day, future)).hasSize(1);
    }}
