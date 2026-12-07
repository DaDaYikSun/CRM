package com.dadayiksun.crm.contact.repository;

import com.dadayiksun.crm.cycle.domain.ContactState;
import com.dadayiksun.crm.cycle.domain.Schedule;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.contact.domain.HouseholdRule;
import com.dadayiksun.crm.support.RealDbTest;

/**
 * contact 저장소 SQL을 실제 MySQL 8.0으로 본다 (#325, #234 후속). 메모리 Fake로는 보지 못한 것:
 * <ul>
 *   <li>{@code clearConverted}: 그 주기의 전환 표시만 지우고 CHECK(ck_contact_converted)를 지킨다 (POL-MISS-005~007)</li>
 *   <li>{@code householdSchedules}: 같은 집 진행 중 주기를 고르고 {@code FOR UPDATE OF s}로 schedule 행만 잠근다 (MySQL 8 문법)</li>
 *   <li>{@code scheduleState}: {@code NOT EXISTS}로 '마지막 결과 행'인지 가리고 {@code FOR UPDATE OF s}로 주기만 잠근다 (#178)</li>
 *   <li>{@code forEdit}: 고칠 연락 행을 잠근다</li>
 * </ul>
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class ContactRepositoryDbTest extends RealDbTest {

    @Autowired
    private ContactLogRepository logs;
    @Autowired
    private ContactQuery query;
    @Autowired
    private ContactEditRepository edits;

    private static final LocalDate DUE = LocalDate.of(2026, 12, 1);

    // ---------------------------------------------------------------- clearConverted

    @Test
    void 전환_표시를_지우면_그_주기의_행만_전환이_풀린다() {
        long desk = staff("데스크가");
        long guardian = guardian(desk, "OK");
        long pet = pet(guardian, "보리", desk);
        long schedule = groomingSchedule(pet, DUE);
        long otherSchedule = vaccineSchedule(pet, "DHPPL", DUE, null);
        long visit = groomingVisit(pet, DUE.plusDays(3), desk);

        long converted = phoneContact(schedule, "NO_ANSWER", DUE.atTime(10, 0), desk);
        long notConverted = phoneContact(schedule, "NO_ANSWER", DUE.atTime(9, 0), desk);
        long otherConverted = phoneContact(otherSchedule, "NO_ANSWER", DUE.atTime(11, 0), desk);
        logs.markConverted(converted, visit);
        logs.markConverted(otherConverted, visit);

        logs.clearConverted(schedule);

        assertThat(conversion(converted)).isEqualTo(tuple(false, null));
        assertThat(conversion(notConverted)).isEqualTo(tuple(false, null));
        assertThat(conversion(otherConverted)).isEqualTo(tuple(true, visit)); // 다른 주기는 그대로
    }

    @Test
    void 전환된_행이_없는_주기에_지워도_아무것도_바뀌지_않는다() {
        long desk = staff("데스크가");
        long schedule = groomingSchedule(pet(guardian(desk, "OK"), "보리", desk), DUE);
        long row = phoneContact(schedule, "BOOKED", DUE.atTime(10, 0), desk);

        logs.clearConverted(schedule);

        assertThat(conversion(row)).isEqualTo(tuple(false, null));
    }

    private org.assertj.core.groups.Tuple conversion(long contactLogId) {
        Map<String, Object> r = jdbc.queryForMap(
                "SELECT is_converted, converted_visit_id FROM contact_log WHERE contact_log_id = ?", contactLogId);
        Object visit = r.get("converted_visit_id");
        return tuple(bool(r.get("is_converted")), visit == null ? null : ((Number) visit).longValue());
    }

    // ---------------------------------------------------------------- householdSchedules (FOR UPDATE OF s)

    @Test
    void 같은_집_진행_중_주기만_아이_예정일_순으로_고른다() {
        long desk = staff("데스크가");
        long guardian = guardian(desk, "OK");
        LocalDate weekEnd = LocalDate.of(2026, 12, 6);

        long bori = pet(guardian, "보리", desk);
        jdbc.update("UPDATE pet SET contact_hold_until = '2026-12-20' WHERE pet_id = ?", bori);
        long boriGroom = groomingSchedule(bori, LocalDate.of(2026, 12, 3));
        long boriMissed = vaccineSchedule(bori, "DHPPL", LocalDate.of(2026, 12, 20), LocalDate.of(2026, 11, 30)); // 이번 주 뒤지만 누락
        vaccineSchedule(bori, "RABIES", weekEnd.plusDays(1), null); // 이번 주 뒤, 누락 아님 → 빠짐
        long boriEarly = vaccineSchedule(bori, "KENNEL", LocalDate.of(2026, 11, 28), null);
        jdbc.update("UPDATE schedule SET no_answer_count = 1 WHERE schedule_id = ?", boriEarly);

        long gureum = pet(guardian, "구름", desk);
        rainbow(gureum);
        long gureumGroom = groomingSchedule(gureum, weekEnd); // 주 마지막 날은 들어간다

        // 완료된 주기 · 다른 집은 빠진다
        long doneVisit = groomingVisit(gureum, LocalDate.of(2026, 11, 1), desk);
        insert("""
                INSERT INTO schedule (pet_id, service_type, vaccine_type_id, due_date, status, done_visit_id, done_date,
                                      miss_threshold_days)
                SELECT ?, 'VACCINE', vaccine_type_id, '2026-11-01', 'DONE', ?, '2026-11-01', 14
                  FROM vaccine_type WHERE code = 'DHPPL'
                """, gureum, doneVisit);
        long otherGuardian = guardian(desk, "OK");
        groomingSchedule(pet(otherGuardian, "콩이", desk), LocalDate.of(2026, 12, 2));

        // 범위에 주기가 있는 아이: 보리 · 구름 (#657)
        assertThat(query.householdPetIds(guardian, weekEnd)).containsExactly(bori, gureum);
        List<HouseholdRule.Schedule> rows = query.householdSchedules(guardian, weekEnd, List.of(bori, gureum));

        assertThat(rows).containsExactly(
                new HouseholdRule.Schedule(boriEarly, bori, true, LocalDate.of(2026, 12, 20), 1),
                new HouseholdRule.Schedule(boriGroom, bori, true, LocalDate.of(2026, 12, 20), 0),
                new HouseholdRule.Schedule(boriMissed, bori, true, LocalDate.of(2026, 12, 20), 0),
                new HouseholdRule.Schedule(gureumGroom, gureum, false, null, 0));
    }

    @Test
    void 트랜잭션_안에서_고른_주기_행은_잠기고_아이_행은_잠기지_않는다() {
        long desk = staff("데스크가");
        long guardian = guardian(desk, "OK");
        long pet = pet(guardian, "보리", desk);
        long schedule = groomingSchedule(pet, DUE);

        Boolean[] locks = tx().execute(status -> {
            assertThat(query.householdSchedules(guardian, DUE.plusDays(5), List.of(pet)))
                    .extracting(HouseholdRule.Schedule::scheduleId).containsExactly(schedule);
            return new Boolean[] {
                    lockedElsewhere("schedule", "schedule_id", schedule),
                    lockedElsewhere("pet", "pet_id", pet),
                    lockedElsewhere("guardian", "guardian_id", guardian)};
        });

        assertThat(locks).containsExactly(true, false, false);
        // 트랜잭션이 끝나면 풀린다
        assertThat(lockedElsewhere("schedule", "schedule_id", schedule)).isFalse();
    }

    @Test
    void 범위에_주기가_없는_형제는_아이_목록에_없고_넘기지_않은_아이의_주기는_잠그지_않는다() { // #657
        long desk = staff("데스크가");
        long guardian = guardian(desk, "OK");
        long bori = pet(guardian, "보리", desk);
        long boriGroom = groomingSchedule(bori, DUE);
        long gureum = pet(guardian, "구름", desk);
        long gureumGroom = groomingSchedule(gureum, DUE);
        long dubu = pet(guardian, "두부", desk);
        groomingSchedule(dubu, DUE.plusDays(30)); // 이번 주 뒤, 누락 아님 → 범위 밖

        assertThat(query.householdPetIds(guardian, DUE.plusDays(5))).containsExactly(bori, gureum);

        Boolean[] locks = tx().execute(status -> {
            assertThat(query.householdSchedules(guardian, DUE.plusDays(5), List.of(bori)))
                    .extracting(HouseholdRule.Schedule::scheduleId).containsExactly(boriGroom);
            return new Boolean[] {
                    lockedElsewhere("schedule", "schedule_id", boriGroom),
                    lockedElsewhere("schedule", "schedule_id", gureumGroom)};
        });

        assertThat(locks).containsExactly(true, false);
    }

    // ---------------------------------------------------------------- scheduleState (NOT EXISTS, FOR UPDATE OF s) · forEdit

    @Test
    void 마지막_결과_행인지는_연락_시각_같으면_ID로_가리고_결과_없는_모의_발송_행은_보지_않는다() {
        long desk = staff("데스크가");
        long pet = pet(guardian(desk, "OK"), "보리", desk);
        long schedule = groomingSchedule(pet, DUE);
        jdbc.update("UPDATE schedule SET contact_state = 'CLOSED', no_answer_count = 2 WHERE schedule_id = ?", schedule);
        long otherSchedule = vaccineSchedule(pet, "DHPPL", DUE, null);

        long first = phoneContact(schedule, "NO_ANSWER", DUE.atTime(10, 0), desk);
        long tieLow = phoneContact(schedule, "NO_ANSWER", DUE.plusDays(1).atTime(10, 0), desk);
        long tieHigh = phoneContact(schedule, "NO_ANSWER", DUE.plusDays(1).atTime(10, 0), desk);
        mockSms(schedule, DUE.plusDays(1).atTime(10, 0), desk); // 시각이 같고 ID가 더 크지만 결과가 없다
        mockSms(schedule, DUE.plusDays(2).atTime(9, 0), desk); // 더 늦어도 결과가 없다
        phoneContact(otherSchedule, "BOOKED", DUE.plusDays(3).atTime(9, 0), desk); // 다른 주기의 더 늦은 결과

        assertThat(edits.scheduleState(schedule, tieHigh)).hasValue(
                new ContactEditRepository.ScheduleState(Schedule.Status.OPEN, ContactState.CLOSED, 2, true));
        assertThat(edits.scheduleState(schedule, tieLow).orElseThrow().latestResult()).isFalse();
        assertThat(edits.scheduleState(schedule, first).orElseThrow().latestResult()).isFalse();
        assertThat(edits.scheduleState(-1L, first)).isEmpty();
    }

    @Test
    void 주기_상태를_읽으면_주기_행만_배타_잠금하고_연락_행은_배타_잠금하지_않는다() {
        long desk = staff("데스크가");
        long schedule = groomingSchedule(pet(guardian(desk, "OK"), "보리", desk), DUE);
        long me = phoneContact(schedule, "NO_ANSWER", DUE.atTime(10, 0), desk);
        long later = phoneContact(schedule, "NO_ANSWER", DUE.plusDays(1).atTime(10, 0), desk);

        Boolean[] locks = tx().execute(status -> {
            assertThat(edits.scheduleState(schedule, me).orElseThrow().latestResult()).isFalse();
            return new Boolean[] {
                    lockedElsewhere("schedule", "schedule_id", schedule),
                    // 연락 행은 공유 잠금(PR #356의 FOR SHARE)은 걸려도 되고, 배타 잠금만 없으면 된다 (#356 전후 모두 통과)
                    writeLockedElsewhere("contact_log", "contact_log_id", me),
                    writeLockedElsewhere("contact_log", "contact_log_id", later)};
        });

        assertThat(locks).containsExactly(true, false, false);
    }

    @Test
    void 고칠_연락_행을_읽으면_그_행을_잠근다() {
        long desk = staff("데스크가");
        long schedule = groomingSchedule(pet(guardian(desk, "OK"), "보리", desk), DUE);
        long row = phoneContact(schedule, "REFUSED", DUE.atTime(10, 30), desk);
        long otherRow = phoneContact(schedule, "NO_ANSWER", DUE.atTime(9, 0), desk);

        Boolean[] locks = tx().execute(status -> {
            ContactEditRepository.EditTarget t = edits.forEdit(row).orElseThrow();
            assertThat(t.scheduleId()).isEqualTo(schedule);
            assertThat(t.result()).isEqualTo("REFUSED");
            assertThat(t.contactedAt()).isEqualTo(DUE.atTime(10, 30));
            assertThat(t.createdBy()).isEqualTo(desk);
            assertThat(t.edited()).isFalse();
            return new Boolean[] {
                    lockedElsewhere("contact_log", "contact_log_id", row),
                    lockedElsewhere("contact_log", "contact_log_id", otherRow)};
        });

        assertThat(locks).containsExactly(true, false);
        assertThat(edits.forEdit(-1L)).isEmpty();
    }

    // ---------------------------------------------------------------- bookedOpenScheduleIdsOf (#634)

    @Test
    void 예약_취소로_되돌릴_주기는_그_아이_서비스_종류의_예약함인_열린_주기만_고른다() {
        long desk = staff("데스크가");
        long pet = pet(guardian(desk, "OK"), "보리", desk);
        long dhppl = vaccineSchedule(pet, "DHPPL", DUE, null);
        long rabies = vaccineSchedule(pet, "RABIES", DUE, null);
        long kennel = vaccineSchedule(pet, "KENNEL", DUE, null);
        long groom = groomingSchedule(pet, DUE);
        jdbc.update("UPDATE schedule SET contact_state = 'BOOKED' WHERE schedule_id IN (?, ?, ?)", dhppl, kennel, groom);
        jdbc.update("UPDATE schedule SET contact_state = 'NO_ANSWER' WHERE schedule_id = ?", rabies);
        long otherPet = groomingSchedule(pet(guardian(desk, "OK"), "콩이", desk), DUE);
        jdbc.update("UPDATE schedule SET contact_state = 'BOOKED' WHERE schedule_id = ?", otherPet);
        List<Long> types = jdbc.queryForList(
                "SELECT vaccine_type_id FROM vaccine_type WHERE code IN ('DHPPL', 'RABIES') ORDER BY vaccine_type_id", Long.class);

        // 접종: 고른 종류(DHPPL · RABIES) 중 '예약함'인 DHPPL만. KENNEL은 고르지 않은 종류, RABIES는 '전화 안 받음'
        assertThat(query.bookedOpenScheduleIdsOf(pet, com.dadayiksun.crm.visit.domain.ServiceType.VACCINE, types))
                .containsExactly(dhppl);
        // 미용: 그 아이의 미용 주기만 (다른 아이 빠짐)
        assertThat(query.bookedOpenScheduleIdsOf(pet, com.dadayiksun.crm.visit.domain.ServiceType.GROOMING, List.of()))
                .containsExactly(groom);
    }
}
