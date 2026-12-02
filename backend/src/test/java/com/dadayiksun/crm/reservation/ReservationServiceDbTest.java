package com.dadayiksun.crm.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.ReservationLine;
import com.dadayiksun.crm.reservation.service.ReservationCommands.Created;
import com.dadayiksun.crm.reservation.service.ReservationCommands.Draft;
import com.dadayiksun.crm.reservation.service.ReservationService;
import com.dadayiksun.crm.support.RealDbTest;

/**
 * 예약 API의 SQL을 실제 MySQL로 본다 (#431, DB 설계 4-15 · 4-16): 만들기 · 예약표 · 겹침 · 취소.
 * 날짜는 오늘(한국 시간) 뒤 첫 평일이라 다른 테스트 행과 겹치지 않게 테스트마다 새 미용사를 쓴다.
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class ReservationServiceDbTest extends RealDbTest {

    @Autowired
    private ReservationService service;
    @Autowired
    private KstClock clock;

    /** 내일부터 쉬는 요일(일요일, 기본 설정값)이 아닌 첫 날 */
    private LocalDate nextOpenDay() {
        LocalDate d = clock.today().plusDays(1);
        return d.getDayOfWeek() == DayOfWeek.SUNDAY ? d.plusDays(1) : d;
    }

    private long groomer(String name) {
        return insert("INSERT INTO staff (login_id, password_hash, name, role) VALUES (?, 'not-a-hash', ?, 'GROOMER')",
                "dbtest-" + UUID.randomUUID().toString().substring(0, 12), name);
    }

    @Test
    void 미용_예약을_만들면_예약표에_담당_미용사와_함께_보이고_같은_미용사_겹침은_막힌다() {
        long desk = staff("데스크가");
        long groomer = groomer("미용가");
        long g = guardian(desk, "OK");
        long p = pet(g, "보리", desk); // 중모 → 60분
        LocalDate day = nextOpenDay();

        Created created = service.create(new Draft(p, "GROOMING", List.of(), day, LocalTime.of(11, 0), groomer,
                "엉킴"), null, desk);
        assertThat(created.endTime()).isEqualTo(LocalTime.of(12, 0));

        List<ReservationLine> lines = service.lines(day, day, "GROOMING", null).stream()
                .filter(l -> l.reservationId() == created.reservationId()).toList();
        assertThat(lines).singleElement().satisfies(l -> {
            assertThat(l.startTime()).isEqualTo("11:00");
            assertThat(l.endTime()).isEqualTo("12:00");
            assertThat(l.groomer().name()).isEqualTo("미용가");
            assertThat(l.status()).isEqualTo("BOOKED");
            assertThat(l.phoneLast4()).isEqualTo("0000");
            assertThat(l.fromContact()).isFalse();
        });

        // 다른 아이로 같은 미용사 · 겹치는 시간: 미용사 겹침 검사만으로 막혀야 한다 (POL-RSV-008, PR #466 CodeRabbit 리뷰)
        long other = pet(g, "초코", desk);
        assertThatThrownBy(() -> service.create(new Draft(other, "GROOMING", List.of(), day, LocalTime.of(11, 30),
                groomer, null), null, desk)).satisfies(e -> assertThat(((ApiException) e).code())
                        .isEqualTo(ErrorCode.RESERVATION_CONFLICT));
    }

    @Test
    void 접종_예약은_종류를_여러_개_담고_취소하면_지우지_않고_상태로_남는다() {
        long desk = staff("데스크나");
        long g = guardian(desk, "OK");
        long p = pet(g, "초코", desk);
        LocalDate day = nextOpenDay();
        List<Long> types = jdbc.queryForList("SELECT vaccine_type_id FROM vaccine_type WHERE is_active = 1 "
                + "ORDER BY vaccine_type_id LIMIT 2", Long.class);

        Created created = service.create(new Draft(p, "VACCINE", types, day, LocalTime.of(10, 30), null, null), null,
                desk);
        ReservationLine line = service.lines(day, day, "VACCINE", types.get(0)).stream()
                .filter(l -> l.reservationId() == created.reservationId()).findFirst().orElseThrow();
        assertThat(line.vaccineTypes()).hasSize(2);
        assertThat(line.groomer()).isNull();

        assertThat(service.cancel(created.reservationId(), desk)).isEqualTo("CANCELED"); // 내일 이후라 당일 취소 아님
        assertThat(jdbc.queryForObject("SELECT status FROM reservation WHERE reservation_id = ?", String.class,
                created.reservationId())).isEqualTo("CANCELED");
        assertThat(jdbc.queryForObject("SELECT canceled_by FROM reservation WHERE reservation_id = ?", Long.class,
                created.reservationId())).isEqualTo(desk);
    }
}
