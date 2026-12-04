package com.dadayiksun.crm.dashboard.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.support.RealDbTest;

/** 예약 지표 SQL을 실제 MySQL로 본다 (FR-RSV-007, 정책 2-10 [제안], #438). */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class ReservationMetricsQueryDbTest extends RealDbTest {

    @Autowired
    private ReservationMetricsQuery query;

    private long reservation(long petId, long guardianId, long staff, LocalDate day, String status) {
        return insert("""
                INSERT INTO reservation (pet_id, guardian_id, service_type, reserved_on, start_time, end_time, status, created_by)
                VALUES (?, ?, 'GROOMING', ?, '10:00', '11:00', ?, ?)
                """, petId, guardianId, day, status, staff);
    }

    @Test
    void 결과가_정해진_예약만_기간_안에서_세고_무지개다리_아이의_예약은_뺀다() {
        // 다른 DB 테스트가 남긴 행이 있어도 맞게, 아무도 쓰지 않을 먼 기간으로 본다
        LocalDate from = LocalDate.of(2031, 3, 1);
        LocalDate to = LocalDate.of(2031, 3, 31);
        long desk = staff("데스크예약지표");
        long g = guardian(desk, "OK");
        long pet = pet(g, "보리", desk);
        reservation(pet, g, desk, from, "VISITED");              // 기간 첫날, 방문함
        reservation(pet, g, desk, from.plusDays(3), "VISITED");  // 방문함
        reservation(pet, g, desk, from.plusDays(5), "NO_SHOW");  // 노쇼
        reservation(pet, g, desk, to, "CANCELED_SAME_DAY");      // 기간 마지막 날, 당일 취소
        reservation(pet, g, desk, from.plusDays(9), "BOOKED");   // 아직 예약됨: 대상 아님
        reservation(pet, g, desk, from.plusDays(10), "CANCELED"); // 날짜 전 취소: 대상 아님
        reservation(pet, g, desk, from.minusDays(1), "NO_SHOW"); // 기간 밖
        reservation(pet, g, desk, to.plusDays(1), "VISITED");    // 기간 밖 (4월 1일. 빈 기간 확인은 5월로 본다)
        long rainbowPet = pet(g, "구름", desk);
        reservation(rainbowPet, g, desk, from.plusDays(2), "VISITED"); // 무지개다리 아이: 방문함이어도 뺀다
        reservation(rainbowPet, g, desk, from.plusDays(4), "NO_SHOW");
        rainbow(rainbowPet);

        var c = query.counts(from, to);

        assertThat(c.visited()).isEqualTo(2);
        assertThat(c.noShow()).isEqualTo(1);
        assertThat(c.sameDayCanceled()).isEqualTo(1);
        assertThat(c.total()).isEqualTo(4);
        assertThat(query.counts(LocalDate.of(2031, 5, 1), LocalDate.of(2031, 5, 31)).total()).isZero();
    }
}
