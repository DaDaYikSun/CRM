package com.dadayiksun.crm.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;

import com.dadayiksun.crm.auth.domain.StaffDeactivatedEvent;
import com.dadayiksun.crm.auth.service.StaffAccountService;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.customer.domain.PetProfileChangedEvent;
import com.dadayiksun.crm.reservation.repository.ReservationRepository;
import com.dadayiksun.crm.support.RealDbTest;

/**
 * 예약 전날 안내 · 무지개다리 · 미용사 비활성화 SQL을 실제 MySQL로 본다 (#633, POL-RSV-017 · 019 · 020).
 * 이벤트는 실제 리스너로 같은 트랜잭션에서 듣는다.
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class ReservationCleanupDbTest extends RealDbTest {

    @Autowired
    private ReservationRepository repo;
    @Autowired
    private ApplicationEventPublisher events;
    @Autowired
    private KstClock clock;
    @Autowired
    private StaffAccountService staffAccounts;

    private static final LocalDate DAY = LocalDate.of(2030, 1, 10);

    private long groomer() {
        return insert("INSERT INTO staff (login_id, password_hash, name, role) VALUES (?, 'not-a-hash', '미용가', 'GROOMER')",
                "dbtest-" + UUID.randomUUID().toString().substring(0, 12));
    }

    private long reservation(long pet, long guardian, String status, Long groomer, long desk) {
        return reservation(pet, guardian, status, groomer, desk, DAY);
    }

    private long reservation(long pet, long guardian, String status, Long groomer, long desk, LocalDate on) {
        return insert("""
                INSERT INTO reservation (pet_id, guardian_id, service_type, reserved_on, start_time, end_time, groomer_staff_id,
                                         status, created_by, created_at)
                VALUES (?, ?, 'GROOMING', ?, '10:00', '11:00', ?, ?, ?, '2020-01-01 09:00:00')
                """, pet, guardian, on, groomer, status, desk);
    }

    /** 테스트는 DB를 지우지 않고 같이 쓴다: 이 테스트가 만든 예약만 본다 (PR #654 CodeRabbit 리뷰) */
    private List<Long> reminderTargetsAmong(long... ids) {
        List<Long> mine = java.util.Arrays.stream(ids).boxed().toList();
        return repo.findReminderTargets(DAY, LocalDateTime.of(2030, 1, 9, 18, 0)).stream()
                .map(ReservationRepository.ReminderTarget::reservationId).filter(mine::contains).toList();
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("SELECT status, canceled_by, groomer_staff_id, reminder_sent_at FROM reservation"
                + " WHERE reservation_id = ?", id);
    }

    @Test
    void 무지개다리가_되면_남은_예약됨만_취소되고_전날_안내_대상에서도_빠진다() {
        long desk = staff("데스크가");
        long g = guardian(desk, "OK");
        long bori = pet(g, "보리", desk);
        long kong = pet(g, "콩이", desk);
        long booked = reservation(bori, g, "BOOKED", null, desk);
        long visited = reservation(bori, g, "VISITED", null, desk);
        long other = reservation(kong, g, "BOOKED", null, desk);
        long yesterday = reservation(bori, g, "BOOKED", null, desk, clock.today().minusDays(1)); // 데스크가 노쇼 · 방문으로 정리

        rainbow(bori);
        // 취소 전에도 무지개다리 아이는 안내 대상이 아니다 (이 변경 전에 남은 예약 대비)
        assertThat(reminderTargetsAmong(booked, visited, other)).containsExactly(other);

        tx().executeWithoutResult(s -> events.publishEvent(new PetProfileChangedEvent(bori)));

        assertThat(row(booked).get("status")).isEqualTo("CANCELED");
        assertThat(row(booked).get("canceled_by")).isNull(); // 자동 취소
        assertThat(row(visited).get("status")).isEqualTo("VISITED");
        assertThat(row(other).get("status")).isEqualTo("BOOKED");
        assertThat(row(yesterday).get("status")).isEqualTo("BOOKED"); // 지난 날짜는 남은 예약이 아니다

        // 되돌려도 되살리지 않는다 (POL-END-004)
        jdbc.update("UPDATE pet SET status = 'ACTIVE', rainbow_at = NULL WHERE pet_id = ?", bori);
        tx().executeWithoutResult(s -> events.publishEvent(new PetProfileChangedEvent(bori)));
        assertThat(row(booked).get("status")).isEqualTo("CANCELED");
    }

    @Test
    void 날짜를_옮기면_보낸_표시가_지워지고_시각만_바꾸면_남는다() {
        long desk = staff("데스크가");
        long g = guardian(desk, "OK");
        long r = reservation(pet(g, "보리", desk), g, "BOOKED", null, desk);
        jdbc.update("UPDATE reservation SET reminder_sent_at = '2030-01-09 18:00:00' WHERE reservation_id = ?", r);

        repo.updateTime(r, DAY, LocalTime.of(14, 0), LocalTime.of(15, 0), null, null, desk);
        assertThat(row(r).get("reminder_sent_at")).isNotNull();

        repo.updateTime(r, DAY.plusDays(2), LocalTime.of(14, 0), LocalTime.of(15, 0), null, null, desk);
        assertThat(row(r).get("reminder_sent_at")).isNull();
    }

    @Test
    void 미용사를_비활성화하면_그_미용사의_예약됨만_담당_미정이_된다() {
        long desk = staff("데스크가");
        long kim = groomer();
        long lee = groomer();
        long g = guardian(desk, "OK");
        long p = pet(g, "보리", desk);
        long booked = reservation(p, g, "BOOKED", kim, desk);
        long visited = reservation(p, g, "VISITED", kim, desk);
        long others = reservation(p, g, "BOOKED", lee, desk);
        long past = reservation(p, g, "BOOKED", kim, desk, clock.today().minusDays(1));

        tx().executeWithoutResult(s -> events.publishEvent(new StaffDeactivatedEvent(kim)));

        assertThat(row(booked).get("groomer_staff_id")).isNull();
        assertThat(((Number) row(visited).get("groomer_staff_id")).longValue()).isEqualTo(kim); // 지난 기록은 그대로
        assertThat(((Number) row(others).get("groomer_staff_id")).longValue()).isEqualTo(lee);
        assertThat(((Number) row(past).get("groomer_staff_id")).longValue()).isEqualTo(kim); // 지난 날짜는 남은 예약이 아니다
    }

    /**
     * 예약 저장이 예약 쓰기 잠금을 잡고 있는 사이 그 미용사를 비활성화해도 교착하지 않는다 (PR #654 이종민 리뷰).
     * 예약 저장: 설정 행 잠금 → 예약 INSERT(외래 키로 직원 행 공유 잠금). 비활성화도 설정 행을 먼저 기다리고 직원 행은 그 뒤에 바꿔
     * 한 줄로 선다. 직원 행을 먼저 잠그면 두 쪽이 서로 기다려 InnoDB가 한쪽을 롤백한다.
     */
    @Test
    void 예약_저장_중에_미용사를_비활성화해도_교착하지_않고_그_예약까지_담당_미정이_된다() throws Exception {
        long desk = staff("데스크타");
        long g = guardian(desk, "OK");
        long bori = pet(g, "보리", desk);
        long groomer = groomer();
        java.util.concurrent.CountDownLatch locked = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<Long> save = pool.submit(() -> tx().execute(st -> {
                repo.lockReservationWrites(); // 예약 만들기처럼 설정 행부터
                locked.countDown();
                waitForLockWait(); // 비활성화가 잠금을 기다리기 시작한 뒤에 INSERT
                return reservation(bori, g, "BOOKED", groomer, desk);
            }));
            locked.await(5, java.util.concurrent.TimeUnit.SECONDS);
            java.util.concurrent.Future<?> deactivate = pool.submit(() -> staffAccounts.update(groomer, null, false));

            long saved = save.get(20, java.util.concurrent.TimeUnit.SECONDS);
            deactivate.get(20, java.util.concurrent.TimeUnit.SECONDS);

            assertThat(row(saved).get("groomer_staff_id")).isNull();
            assertThat(jdbc.queryForObject("SELECT is_active FROM staff WHERE staff_id = ?", Boolean.class, groomer)).isFalse();
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * 미용사가 방문을 저장하는 사이 그 미용사를 비활성화해도 교착하지 않는다 (PR #654 CodeRabbit 리뷰).
     * 방문 저장: 방문 INSERT(외래 키로 직원 행 공유 잠금) → 그 날 예약 행 잠금. 비활성화는 직원 행을 예약 행보다 먼저 바꿔
     * 방문 저장이 끝나기를 기다린다. 예약 행을 먼저 잡으면 두 쪽이 서로 기다린다.
     */
    @Test
    void 방문_저장_중에_그_미용사를_비활성화해도_교착하지_않고_예약은_담당_미정이_된다() throws Exception {
        long desk = staff("데스크파");
        long g = guardian(desk, "OK");
        long bori = pet(g, "보리", desk);
        long groomer = groomer();
        long booked = reservation(bori, g, "BOOKED", groomer, desk);
        java.util.concurrent.CountDownLatch inserted = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<java.util.Optional<Long>> visit = pool.submit(() -> tx().execute(st -> {
                groomingVisit(bori, clock.today(), groomer); // 방문 저장처럼 미용사가 쓴 방문 먼저 (직원 행 공유 잠금)
                inserted.countDown();
                waitForLockWait(); // 비활성화가 직원 행을 기다리기 시작한 뒤에
                return repo.lockBookedForVisit(bori, "GROOMING", null, DAY); // 이어서 그 예약 행 (ReservationVisitListener처럼)
            }));
            inserted.await(5, java.util.concurrent.TimeUnit.SECONDS);
            java.util.concurrent.Future<?> deactivate = pool.submit(() -> staffAccounts.update(groomer, null, false));

            assertThat(visit.get(20, java.util.concurrent.TimeUnit.SECONDS)).contains(booked);
            deactivate.get(20, java.util.concurrent.TimeUnit.SECONDS);

            assertThat(row(booked).get("groomer_staff_id")).isNull();
            assertThat(jdbc.queryForObject("SELECT is_active FROM staff WHERE staff_id = ?", Boolean.class, groomer)).isFalse();
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * 비활성화가 잠금을 기다리기 시작할 시간을 준다. 잠금 대기는 innodb_lock_wait_timeout(기본 50초)까지라 1초 뒤에도 기다리는 중이다.
     * information_schema.innodb_trx로 확인하면 PROCESS 권한이 없는 로컬 계정에서 못 읽어 시간으로 둔다
     */
    private static void waitForLockWait() {
        try {
            Thread.sleep(1_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
