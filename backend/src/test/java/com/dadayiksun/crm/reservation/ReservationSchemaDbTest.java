package com.dadayiksun.crm.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import com.dadayiksun.crm.support.RealDbTest;

/**
 * 예약 마이그레이션(V11, #430)을 실제 MySQL로 본다: 빈 DB에서 앱을 켜면 예약 테이블과 기본 설정값이 생긴다 (이슈 완료 조건).
 * 30분 칸 · 접종은 담당 미용사 없음 CHECK(DB 설계 4-15, POL-RSV-005 · 008)와 상태 기본값(POL-RSV-009)도 본다.
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class ReservationSchemaDbTest extends RealDbTest {

    @Test
    void 예약_설정값_9행이_정책_6장_기본값으로_들어간다() {
        Map<String, String> settings = jdbc.queryForList(
                        "SELECT setting_key, setting_value FROM setting WHERE setting_key LIKE 'RESERVATION\\_%'")
                .stream()
                .collect(Collectors.toMap(r -> (String) r.get("setting_key"), r -> (String) r.get("setting_value")));
        assertThat(settings).containsExactlyInAnyOrderEntriesOf(Map.of(
                "RESERVATION_OPEN_TIME", "10:00",
                "RESERVATION_CLOSE_TIME", "19:00",
                "RESERVATION_CLOSED_WEEKDAYS", "SUN",
                "RESERVATION_VACCINE_MINUTES", "30",
                "RESERVATION_GROOM_MINUTES_SHORT", "60",
                "RESERVATION_GROOM_MINUTES_MEDIUM", "60",
                "RESERVATION_GROOM_MINUTES_LONG", "120",
                "RESERVATION_GROOM_MINUTES_CURLY", "120",
                "RESERVATION_VACCINE_PER_SLOT", "2"));
    }

    @Test
    void 접종_예약은_종류를_여러_개_담고_상태_기본값은_예약됨() {
        long desk = staff("데스크가");
        long g = guardian(desk, "OK");
        long p = pet(g, "보리", desk);
        long id = insert("""
                INSERT INTO reservation (pet_id, guardian_id, service_type, reserved_on, start_time, end_time, created_by)
                VALUES (?, ?, 'VACCINE', '2026-12-09', '10:30', '11:00', ?)
                """, p, g, desk);
        jdbc.update("""
                INSERT INTO reservation_vaccine_type (reservation_id, vaccine_type_id)
                SELECT ?, vaccine_type_id FROM vaccine_type ORDER BY vaccine_type_id LIMIT 2
                """, id);

        assertThat(jdbc.queryForObject("SELECT status FROM reservation WHERE reservation_id = ?", String.class, id))
                .isEqualTo("BOOKED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reservation_vaccine_type WHERE reservation_id = ?",
                Integer.class, id)).isEqualTo(2);
    }

    @Test
    void 칸_시작이_아닌_시각과_담당_미용사가_있는_접종_예약은_DB가_막는다() {
        long desk = staff("데스크나");
        long groomer = staff("미용사가");
        long g = guardian(desk, "OK");
        long p = pet(g, "초코", desk);
        // 10:15 시작은 30분 칸이 아니다 (POL-RSV-005)
        assertThatThrownBy(() -> insert("""
                INSERT INTO reservation (pet_id, guardian_id, service_type, reserved_on, start_time, end_time, created_by)
                VALUES (?, ?, 'GROOMING', '2026-12-09', '10:15', '11:15', ?)
                """, p, g, desk)).satisfies(ReservationSchemaDbTest::isCheckViolation);
        // 접종 예약에는 담당 미용사가 없다 (POL-RSV-008)
        assertThatThrownBy(() -> insert("""
                INSERT INTO reservation (pet_id, guardian_id, service_type, reserved_on, start_time, end_time,
                                         groomer_staff_id, created_by)
                VALUES (?, ?, 'VACCINE', '2026-12-09', '10:00', '10:30', ?, ?)
                """, p, g, groomer, desk)).satisfies(ReservationSchemaDbTest::isCheckViolation);
        // 미용 예약은 담당 미용사를 둘 수 있고 끝이 시작보다 늦어야 한다
        assertThat(insert("""
                INSERT INTO reservation (pet_id, guardian_id, service_type, reserved_on, start_time, end_time,
                                         groomer_staff_id, created_by)
                VALUES (?, ?, 'GROOMING', '2026-12-09', '11:00', '12:00', ?, ?)
                """, p, g, groomer, desk)).isPositive();
    }

    /**
     * MySQL CHECK 위반(오류 3819)인가. Spring은 이 오류를 무결성 위반으로 분류하지 않아(SQLSTATE HY000) 예외 종류 대신
     * 원인 체인의 MySQL 오류 코드로 본다 (PR #456 CodeRabbit 리뷰, CI 실패)
     */
    private static void isCheckViolation(Throwable e) {
        Throwable t = e;
        while (t != null && !(t instanceof SQLException)) {
            t = t.getCause();
        }
        assertThat(t).as("SQLException 원인").isNotNull();
        assertThat(((SQLException) t).getErrorCode()).isEqualTo(3819);
    }
}
