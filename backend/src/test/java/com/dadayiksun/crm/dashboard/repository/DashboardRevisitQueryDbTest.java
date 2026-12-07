package com.dadayiksun.crm.dashboard.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.support.RealDbTest;

/**
 * 재방문율 · 누락률 · 추이 SQL을 실제 MySQL로 본다 (FR-DASH-001 · 002 · 004 · 007 · 008, POL-MISS-003 · 004, #639).
 * Service 테스트는 이 쿼리를 Fake로 바꿔 끼우므로, 아이별 묶음과 월요일 시작 주는 여기서만 잡힌다.
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class DashboardRevisitQueryDbTest extends RealDbTest {

    @Autowired
    private DashboardMetricsQuery metrics;
    @Autowired
    private DashboardTrendQuery trend;

    /** 완료된 미용 주기 (방문 하나가 완료시킴) */
    private long doneGrooming(long petId, LocalDate due, int gapDays, long staff) {
        LocalDate doneDate = due.plusDays(gapDays);
        long visit = groomingVisit(petId, doneDate, staff);
        return insert("""
                INSERT INTO schedule (pet_id, service_type, due_date, status, miss_threshold_days, done_visit_id,
                                      done_date, gap_days)
                VALUES (?, 'GROOMING', ?, 'DONE', 14, ?, ?, ?)
                """, petId, due, visit, doneDate, gapDays);
    }

    @Test
    void 아이마다_결과_하나로_세고_추이의_주는_월요일에_시작한다() {
        // 테스트는 행을 지우지 않으므로, 같은 DB로 다시 돌려도 이전 실행과 겹치지 않게 실행마다 먼 주를 무작위로 고른다
        LocalDate monday = LocalDate.of(2040, 1, 2).plusWeeks(ThreadLocalRandom.current().nextInt(2000));
        LocalDate wednesday = monday.plusDays(2);
        LocalDate from = monday;
        LocalDate to = monday.plusDays(13);
        assertThat(wednesday.getDayOfWeek()).isEqualTo(DayOfWeek.WEDNESDAY);

        long desk = staff("데스크지표");
        long g = guardian(desk, "OK");
        long x = pet(g, "보리", desk);
        long y = pet(g, "콩이", desk);
        long rainbowPet = pet(g, "구름", desk);

        doneGrooming(x, wednesday, 0, desk);                  // x의 첫 주기: 제날 완료
        groomingScheduleMissed(y, wednesday, wednesday.plusDays(14)); // y: 누락 판정
        doneGrooming(x, wednesday.plusDays(7), -2, desk);     // x의 두 번째 주기: 다음 주, 이틀 일찍 완료
        doneGrooming(rainbowPet, wednesday, 0, desk);         // 무지개다리 아이는 뺀다
        rainbow(rainbowPet);

        // 재방문: 주기는 3개지만 아이는 2명 (x 하나, y 하나), 누락 아이 1명
        var revisit = metrics.revisit(from, to).stream()
                .filter(r -> r.serviceType().equals("GROOMING")).findFirst().orElseThrow();
        assertThat(revisit.pets()).isEqualTo(2);
        assertThat(revisit.missedPets()).isEqualTo(1);

        // 완료된 주기 둘의 gap_days 평균: (0 + -2) / 2
        var gap = metrics.gapAverage(from, to).stream()
                .filter(r -> r.serviceType().equals("GROOMING")).findFirst().orElseThrow();
        assertThat(gap.avgGapDays()).isEqualTo(-1.0);

        // 추이: 수요일 예정은 그 주 월요일(2/28) 줄, 다음 주 주기는 3/7 줄
        var weeks = trend.weeklyRevisit(from, to).stream()
                .filter(r -> r.serviceType().equals("GROOMING")).toList();
        assertThat(weeks).extracting(DashboardTrendQuery.WeeklyRevisit::weekStart)
                .containsExactly(monday, monday.plusDays(7));
        assertThat(weeks.get(0).pets()).isEqualTo(2);
        assertThat(weeks.get(0).missedPets()).isEqualTo(1);
        assertThat(weeks.get(1).pets()).isEqualTo(1);
        assertThat(weeks.get(1).missedPets()).isZero();

        // 분포: 일찍 1, 제날(0~7일 늦게) 1, 누락 1
        var dist = trend.distribution(from, to).stream()
                .filter(r -> r.serviceType().equals("GROOMING")).findFirst().orElseThrow();
        assertThat(dist.early()).isEqualTo(1);
        assertThat(dist.late0to7()).isEqualTo(1);
        assertThat(dist.late8plus()).isZero();
        assertThat(dist.missed()).isEqualTo(1);

        // 기간 밖이면 비어 있다
        assertThat(metrics.revisit(to.plusDays(1), to.plusDays(30))).isEmpty();
    }

    /** 누락 판정이 저장된 진행 중 미용 주기 */
    private long groomingScheduleMissed(long petId, LocalDate due, LocalDate missedAt) {
        return insert("""
                INSERT INTO schedule (pet_id, service_type, due_date, missed_at, miss_threshold_days)
                VALUES (?, 'GROOMING', ?, ?, 14)
                """, petId, due, missedAt);
    }
}
