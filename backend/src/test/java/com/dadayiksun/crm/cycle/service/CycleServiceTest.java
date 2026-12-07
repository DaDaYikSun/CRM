package com.dadayiksun.crm.cycle.service;

import com.dadayiksun.crm.cycle.domain.ContactState;
import static com.dadayiksun.crm.cycle.domain.VaccinePhase.BOOSTER;
import static com.dadayiksun.crm.cycle.domain.VaccinePhase.PRIMARY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.dadayiksun.crm.cycle.domain.GroomInterval;
import com.dadayiksun.crm.cycle.domain.GroomIntervalBasis;
import com.dadayiksun.crm.cycle.domain.PetProfile;
import com.dadayiksun.crm.cycle.domain.Schedule;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.cycle.domain.VaccineRule;
import com.dadayiksun.crm.cycle.domain.VisitInfo;

/** C4 흐름: 첫 예정 · 방문 완료(K20 · T16) · 다시 계산(POL-CYC-005) · 누락 판정 · 기준 복사(POL-MISS-001). */
class CycleServiceTest {

    static final long RABIES = 4L;
    static final List<VaccineRule> RABIES_RULES = List.of(
            new VaccineRule(PRIMARY, 90, 365, 365, 1),
            new VaccineRule(BOOSTER, 365, null, 365, null));
    static final LocalDate TODAY = LocalDate.of(2026, 11, 25);

    CycleFakes.Schedules schedules;
    CycleFakes.Source source;
    CycleService service;

    @BeforeEach
    void setUp() {
        schedules = new CycleFakes.Schedules();
        source = new CycleFakes.Source();
        source.savedGroom = schedules.groomIntervals;
        source.rules.put(RABIES, RABIES_RULES);
        schedules.activePet = petId -> source.petProfile(petId).map(PetProfile::active).orElse(false);
        service = new CycleService(schedules, source, CycleFakes.settings(14), CycleFakes.clockAt(TODAY));
    }

    private Schedule open(long petId, ServiceType service, Long type) {
        return schedules.findOpen(petId, service, type).orElseThrow();
    }

    @Nested
    @DisplayName("아이 등록됨 → 첫 예정 일정 (DB 설계 5-1)")
    class Initial {

        @Test
        void 어린_강아지는_종류마다_첫_예정이_생기고_미용_기록이_없으면_미용_예정은_없다() {
            // 2026-10-01생, 단모(70일), 오늘 등록. 미용은 이 병원 미용 기록이 1회 이상인 아이만 (POL-CYC-002, #338)
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2026, 10, 1), true, 70, TODAY));
            service.createInitialSchedules(1);

            assertThat(open(1, ServiceType.VACCINE, RABIES).dueDate()).isEqualTo(LocalDate.of(2026, 12, 30)); // +90일
            assertThat(schedules.findOpen(1, ServiceType.GROOMING, null)).isEmpty();
            // 미용 기록이 없으면 개인 미용 주기도 비운다 (정책 7-3, #363)
            assertThat(schedules.groomIntervals).containsEntry(1L, null);
        }

        @Test
        void 고양이_기타는_접종_예정을_만들지_않는다() {
            // 접종 규칙 표는 강아지 기준이라 고양이 · 기타는 접종 예정 없음 (#414)
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2026, 10, 1), true, 70, TODAY, false));
            service.createInitialSchedules(1);

            assertThat(schedules.findOpen(1, ServiceType.VACCINE, RABIES)).isEmpty();
            assertThat(schedules.findOpenByPet(1)).isEmpty();
        }

        @Test
        void 첫_미용을_기록하면_그때부터_다음_미용_예정이_생긴다() {
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2026, 10, 1), true, 70, TODAY));
            service.createInitialSchedules(1);
            source.visits.add(new VisitInfo(50, 1, ServiceType.GROOMING, null, TODAY));
            service.onVisitRecorded(50);

            // 기록 1회: 털 유형 기본 간격 (단모 70일)
            assertThat(open(1, ServiceType.GROOMING, null).dueDate()).isEqualTo(TODAY.plusDays(70));
            assertThat(open(1, ServiceType.GROOMING, null).openedByVisitId()).isEqualTo(50L);
            assertThat(schedules.groomIntervals.get(1L).basis()).isEqualTo(GroomIntervalBasis.DEFAULT);
            assertThat(schedules.groomIntervals.get(1L).days()).isEqualTo(70);
        }

        @Test
        void 규칙으로_다시_계산해도_미용_기록_없는_아이의_개인_미용_주기는_비어_있다() {
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2026, 10, 1), true, 70, TODAY));
            schedules.saveGroomInterval(1L, new GroomInterval(70, GroomIntervalBasis.DEFAULT)); // 예전에 저장된 값 (#363 전)
            service.recalculateByRule();
            assertThat(schedules.groomIntervals).containsEntry(1L, null);
        }

        @Test
        void 기록_없는_성견의_첫_접종_예정은_등록일이고_등록일보다_앞선_누락은_생기지_않는다() {
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2020, 1, 1), true, 70, TODAY));
            service.createInitialSchedules(1);
            assertThat(open(1, ServiceType.VACCINE, RABIES).dueDate()).isEqualTo(TODAY);

            // 등록 다음 날 판정해도 누락 없음, 기준을 넘기면 그때 누락이고 판정일은 등록일 뒤
            new MissJudgementJob(schedules, CycleFakes.clockAt(TODAY.plusDays(1))).run();
            assertThat(schedules.rows).allMatch(s -> s.missedAt() == null);
            new MissJudgementJob(schedules, CycleFakes.clockAt(TODAY.plusDays(16))).run();
            assertThat(schedules.rows).filteredOn(s -> s.missedAt() != null)
                    .isNotEmpty().allMatch(s -> !s.missedAt().isBefore(TODAY));
        }

        @Test
        void 기록이_있으면_등록일과_상관없이_규칙대로() {
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2020, 1, 1), true, 70, TODAY));
            source.visits.add(new VisitInfo(9, 1, ServiceType.VACCINE, RABIES, LocalDate.of(2020, 4, 1)));
            service.createInitialSchedules(1);
            assertThat(open(1, ServiceType.VACCINE, RABIES).dueDate()).isEqualTo(LocalDate.of(2021, 4, 1));
        }

        @Test
        void 등록_때_누락_기준을_주기에_복사한다() {
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2026, 10, 1), true, 70, TODAY));
            service.createInitialSchedules(1);
            assertThat(schedules.rows).allMatch(s -> s.missThresholdDays() == 14);
        }

        @Test
        void 무지개다리_아이는_만들지_않는다() {
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2026, 10, 1), false, 70, TODAY));
            service.createInitialSchedules(1);
            assertThat(schedules.rows).isEmpty();
        }

        @Test
        void 같은_아이_서비스에_OPEN이_두_개_생기지_않는다() {
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2026, 10, 1), true, 70, TODAY));
            service.createInitialSchedules(1);
            service.createInitialSchedules(1);
            assertThat(schedules.findOpenByPet(1)).hasSize(1); // 광견병 하나 (미용 기록 없음)
        }
    }

    @Nested
    @DisplayName("방문 기록됨 → 완료 · 다음 주기 (K20, T16, POL-MISS-002)")
    class Visit {

        @BeforeEach
        void pet() {
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2025, 1, 1), true, 70, LocalDate.of(2025, 6, 1)));
        }

        private Schedule openWith(LocalDate due, LocalDate missedAt) {
            return schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, due, Schedule.Status.OPEN, 14,
                    null, null, null, missedAt, "NONE", 0, null));
        }

        private CycleService.VisitOutcome visit(long id, LocalDate date) {
            source.visits.add(new VisitInfo(id, 1, ServiceType.VACCINE, RABIES, date));
            return service.onVisitRecorded(id);
        }

        @Test
        void 기준_안_방문은_완료하고_gap_days를_남기고_다음_주기를_연다() {
            openWith(LocalDate.of(2026, 11, 1), null);
            CycleService.VisitOutcome out = visit(10, LocalDate.of(2026, 11, 10));

            Schedule done = schedules.findById(1).orElseThrow();
            assertThat(done.status()).isEqualTo(Schedule.Status.DONE);
            assertThat(done.gapDays()).isEqualTo(9);
            assertThat(done.missedAt()).isNull();
            assertThat(out.completedScheduleId()).isEqualTo(1L);
            // 1회 채움 → 추가접종 365일 뒤
            assertThat(open(1, ServiceType.VACCINE, RABIES).dueDate()).isEqualTo(LocalDate.of(2027, 11, 10));
            assertThat(out.nextScheduleId()).isEqualTo(open(1, ServiceType.VACCINE, RABIES).scheduleId());
        }

        @Test
        void 판정_전_기준_밖_방문은_원래_판정일을_채운다() {
            openWith(LocalDate.of(2026, 11, 1), null);
            visit(10, LocalDate.of(2026, 11, 20));
            assertThat(schedules.findById(1).orElseThrow().missedAt()).isEqualTo(LocalDate.of(2026, 11, 16));
        }

        @Test
        void T16_판정_뒤에_늦게_입력한_기준_안_방문은_판정을_지운다() {
            openWith(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 16));
            visit(10, LocalDate.of(2026, 11, 14));
            assertThat(schedules.findById(1).orElseThrow().missedAt()).isNull();
        }

        @Test
        void 판정_뒤_기준_밖_방문은_판정을_남긴다() {
            openWith(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 16));
            visit(10, LocalDate.of(2026, 11, 24));
            assertThat(schedules.findById(1).orElseThrow().missedAt()).isEqualTo(LocalDate.of(2026, 11, 16));
        }

        @Test
        void 미용_방문은_개인_주기로_다음_미용을_연다() {
            for (int i = 0; i < 3; i++) {
                source.visits.add(new VisitInfo(20 + i, 1, ServiceType.GROOMING, null, LocalDate.of(2026, 9, 1).plusDays(42L * i)));
            }
            service.onVisitRecorded(22);
            // 미용 9/1 · 10/13 · 11/24 → 간격 42 · 42의 중앙값 42, 마지막 미용일 + 42
            assertThat(open(1, ServiceType.GROOMING, null).dueDate()).isEqualTo(LocalDate.of(2026, 11, 24).plusDays(42));
            assertThat(schedules.groomIntervals.get(1L).basis()).isEqualTo(GroomIntervalBasis.MEDIAN);
        }

        @Test
        void 열린_주기가_없을_때_들어온_방문을_다시_처리해도_새_주기를_완료하지_않는다() {
            // PR #202 리뷰: 열린 미용 주기가 없을 때 방문 → 새 OPEN만 연다. 같은 방문을 다시 처리하면 그 OPEN을 닫으면 안 된다
            source.visits.add(new VisitInfo(22, 1, ServiceType.GROOMING, null, LocalDate.of(2026, 11, 24)));
            CycleService.VisitOutcome first = service.onVisitRecorded(22);
            Schedule opened = open(1, ServiceType.GROOMING, null);
            assertThat(first.completedScheduleId()).isNull();
            assertThat(opened.openedByVisitId()).isEqualTo(22L);
            int rows = schedules.rows.size();

            CycleService.VisitOutcome again = service.onVisitRecorded(22);

            assertThat(again).isEqualTo(first);
            assertThat(schedules.rows).hasSize(rows);
            assertThat(schedules.findById(opened.scheduleId()).orElseThrow()).isEqualTo(opened);
        }

        @Test
        void 열린_주기가_없을_때_연_주기는_같은_날_다른_방문으로_닫히지_않는다() {
            source.visits.add(new VisitInfo(22, 1, ServiceType.GROOMING, null, LocalDate.of(2026, 11, 24)));
            service.onVisitRecorded(22);
            long opened = open(1, ServiceType.GROOMING, null).scheduleId();

            source.visits.add(new VisitInfo(23, 1, ServiceType.GROOMING, null, LocalDate.of(2026, 11, 24)));
            CycleService.VisitOutcome dup = service.onVisitRecorded(23);

            assertThat(dup.completedScheduleId()).isNull();
            assertThat(schedules.findById(opened).orElseThrow().status()).isEqualTo(Schedule.Status.OPEN);
            assertThat(dup.nextScheduleId()).isEqualTo(opened);
        }

        @Test
        void 열린_주기가_없을_때_연_주기도_뒤_날짜_방문은_완료한다() {
            source.visits.add(new VisitInfo(22, 1, ServiceType.GROOMING, null, LocalDate.of(2026, 11, 1)));
            service.onVisitRecorded(22);
            long opened = open(1, ServiceType.GROOMING, null).scheduleId();

            source.visits.add(new VisitInfo(23, 1, ServiceType.GROOMING, null, LocalDate.of(2026, 11, 24)));
            CycleService.VisitOutcome next = service.onVisitRecorded(23);

            assertThat(next.completedScheduleId()).isEqualTo(opened);
            assertThat(schedules.findById(opened).orElseThrow().doneVisitId()).isEqualTo(23L);
        }

        @Test
        void 방문으로_연_주기에만_그_방문을_남긴다() {
            openWith(LocalDate.of(2026, 11, 1), null);
            source.visits.add(new VisitInfo(9, 1, ServiceType.GROOMING, null, LocalDate.of(2026, 10, 1))); // 미용 다니는 아이
            visit(10, LocalDate.of(2026, 11, 10));
            assertThat(open(1, ServiceType.VACCINE, RABIES).openedByVisitId()).isEqualTo(10L);
            // 방문과 다른 서비스(미용)로 같이 연 주기는 그 방문이 연 것이 아니다
            assertThat(open(1, ServiceType.GROOMING, null).openedByVisitId()).isNull();
        }

        @Test
        void 같은_방문으로_다시_불려도_아무것도_바뀌지_않는다() {
            openWith(LocalDate.of(2026, 11, 1), null);
            CycleService.VisitOutcome first = visit(10, LocalDate.of(2026, 11, 10));
            int rows = schedules.rows.size();
            CycleService.VisitOutcome again = service.onVisitRecorded(10);
            assertThat(schedules.rows).hasSize(rows);
            assertThat(again).isEqualTo(first);
        }

        @Test
        void 같은_날_같은_종류를_두_번_입력하면_다음_주기를_닫지_않는다() {
            openWith(LocalDate.of(2026, 11, 1), null);
            visit(10, LocalDate.of(2026, 11, 10));
            long next = open(1, ServiceType.VACCINE, RABIES).scheduleId();
            CycleService.VisitOutcome dup = visit(11, LocalDate.of(2026, 11, 10));
            assertThat(dup.completedScheduleId()).isNull();
            assertThat(schedules.findById(next).orElseThrow().status()).isEqualTo(Schedule.Status.OPEN);
        }

        @Test
        void 완료된_주기에_속하는_늦은_기준_안_방문이면_완료를_그_방문으로_옮긴다() {
            // #270 예: 11-01 예정을 11-20(기준 밖)으로 완료 → gap 19, 판정 11-16, 다음 주기 열림
            openWith(LocalDate.of(2026, 11, 1), null);
            visit(10, LocalDate.of(2026, 11, 20));
            long next = open(1, ServiceType.VACCINE, RABIES).scheduleId();
            // 나중에 11-05(기준 안) 방문을 입력
            CycleService.VisitOutcome late = visit(11, LocalDate.of(2026, 11, 5));

            Schedule done = schedules.findById(1).orElseThrow();
            assertThat(done.missedAt()).isNull();
            assertThat(done.doneDate()).isEqualTo(LocalDate.of(2026, 11, 5));
            assertThat(done.gapDays()).isEqualTo(4);
            assertThat(done.doneVisitId()).isEqualTo(11L);
            assertThat(late.completedScheduleId()).isEqualTo(1L); // contact가 이 방문으로 전환을 다시 정한다
            assertThat(schedules.findById(next).orElseThrow().status()).isEqualTo(Schedule.Status.OPEN);
        }

        @Test
        void 기준_안에_완료된_주기도_더_이른_기준_안_방문이면_완료를_옮긴다() {
            openWith(LocalDate.of(2026, 11, 1), null);
            visit(10, LocalDate.of(2026, 11, 10)); // gap 9
            visit(11, LocalDate.of(2026, 11, 3));

            Schedule done = schedules.findById(1).orElseThrow();
            assertThat(done.doneDate()).isEqualTo(LocalDate.of(2026, 11, 3));
            assertThat(done.gapDays()).isEqualTo(2);
            assertThat(done.doneVisitId()).isEqualTo(11L);
        }

        @Test
        void 기준_밖_늦은_입력은_아무것도_바꾸지_않는다() {
            openWith(LocalDate.of(2026, 11, 1), null);
            visit(10, LocalDate.of(2026, 11, 20));
            CycleService.VisitOutcome late = visit(11, LocalDate.of(2026, 11, 18)); // 기준 11-15 밖

            Schedule done = schedules.findById(1).orElseThrow();
            assertThat(done.doneDate()).isEqualTo(LocalDate.of(2026, 11, 20));
            assertThat(done.gapDays()).isEqualTo(19);
            assertThat(done.missedAt()).isEqualTo(LocalDate.of(2026, 11, 16));
            assertThat(done.doneVisitId()).isEqualTo(10L);
            assertThat(late.completedScheduleId()).isNull();
        }

        @Test
        void 같은_날_두_번_입력은_완료를_옮기지_않는다() {
            openWith(LocalDate.of(2026, 11, 1), null);
            visit(10, LocalDate.of(2026, 11, 5));
            CycleService.VisitOutcome dup = visit(11, LocalDate.of(2026, 11, 5));

            assertThat(schedules.findById(1).orElseThrow().doneVisitId()).isEqualTo(10L);
            assertThat(dup.completedScheduleId()).isNull();
        }

        @Test
        void 완료를_옮긴_뒤_그_사이_방문은_다음_주기를_바꾸지_않는다() {
            // PR #287 리뷰: A(11-01 예정)를 11-20 방문 10이 완료하고 다음 주기 B를 엶 → B는 방문 12가 완료
            openWith(LocalDate.of(2026, 11, 1), null);
            visit(10, LocalDate.of(2026, 11, 20));
            long b = open(1, ServiceType.VACCINE, RABIES).scheduleId();
            LocalDate bDue = schedules.findById(b).orElseThrow().dueDate();
            visit(12, bDue);
            // 11-05 방문으로 A의 완료가 옮겨진 뒤, 11-12 방문(A의 옛 완료일과 B를 연 방문 사이)이 늦게 들어옴
            visit(11, LocalDate.of(2026, 11, 5));
            CycleService.VisitOutcome between = visit(13, LocalDate.of(2026, 11, 12));

            Schedule bDone = schedules.findById(b).orElseThrow();
            assertThat(bDone.doneVisitId()).isEqualTo(12L);
            assertThat(bDone.doneDate()).isEqualTo(bDue);
            assertThat(schedules.findById(1).orElseThrow().doneVisitId()).isEqualTo(11L);
            assertThat(between.completedScheduleId()).isNull();
        }

        @Test
        void 옮긴_뒤_같은_방문을_다시_들어도_그대로다() {
            openWith(LocalDate.of(2026, 11, 1), null);
            visit(10, LocalDate.of(2026, 11, 20));
            visit(11, LocalDate.of(2026, 11, 5));
            CycleService.VisitOutcome again = service.onVisitRecorded(11);

            assertThat(again.completedScheduleId()).isEqualTo(1L);
            assertThat(schedules.findById(1).orElseThrow().doneDate()).isEqualTo(LocalDate.of(2026, 11, 5));
        }

        @Test
        void 늦게_입력한_접종으로_횟수가_바뀌면_다음_예정일을_다시_계산한다() {
            // PR #202 CodeRabbit 예시: 1회 행 A, 2회 행 B(30일), 반복 행 C(365일)
            long type = 50L;
            source.rules.put(type, List.of(
                    new VaccineRule(PRIMARY, 0, 10, 30, 1),
                    new VaccineRule(PRIMARY, 10, 60, 30, 2),
                    new VaccineRule(BOOSTER, 60, null, 365, null)));
            LocalDate birth = TODAY.minusDays(40);
            source.pets.put(1L, new PetProfile(1, birth, true, 70, birth));
            source.visits.add(new VisitInfo(31, 1, ServiceType.VACCINE, type, birth));
            source.visits.add(new VisitInfo(32, 1, ServiceType.VACCINE, type, birth.plusDays(30)));
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, type, birth, Schedule.Status.DONE, 14, 31L, birth, 0, null, "NONE", 0, null));
            schedules.put(new Schedule(2, 1, ServiceType.VACCINE, type, birth.plusDays(30), Schedule.Status.DONE, 14, 32L,
                    birth.plusDays(30), 0, null, "NONE", 0, null));
            schedules.put(new Schedule(3, 1, ServiceType.VACCINE, type, birth.plusDays(60), Schedule.Status.OPEN, 14,
                    null, null, null, null, "NONE", 0, null));

            source.visits.add(new VisitInfo(33, 1, ServiceType.VACCINE, type, birth.plusDays(15)));
            service.onVisitRecorded(33);

            assertThat(schedules.findById(3).orElseThrow().dueDate()).isEqualTo(birth.plusDays(395));
        }

        @Test
        void 없는_방문이면_멈춘다() {
            assertThatThrownBy(() -> service.onVisitRecorded(999)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Nested
    @DisplayName("다시 계산 (POL-CYC-005, FR-CYC-003)")
    class Recalc {

        @BeforeEach
        void pet() {
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2026, 10, 1), true, 70, TODAY));
        }

        @Test
        void 아직_오지_않은_예정일만_바뀌고_지난_예정일은_그대로() {
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, LocalDate.of(2027, 1, 1), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            schedules.put(new Schedule(2, 1, ServiceType.GROOMING, null, LocalDate.of(2026, 11, 1), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));

            service.recalculatePet(1);

            assertThat(schedules.findById(1).orElseThrow().dueDate()).isEqualTo(LocalDate.of(2026, 12, 30));
            assertThat(schedules.findById(2).orElseThrow().dueDate()).isEqualTo(LocalDate.of(2026, 11, 1));
        }

        @Test
        void 규칙이_없어진_종류의_아직_오지_않은_주기는_VOID() {
            source.rules.clear();
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, LocalDate.of(2027, 1, 1), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            service.recalculatePet(1);
            assertThat(schedules.findById(1).orElseThrow().status()).isEqualTo(Schedule.Status.VOID);
        }

        @Test
        void 규칙이_없어진_종류라도_예정일이_오늘인_주기는_OPEN으로_남는다() {
            // 예정일이 오늘이면 이미 온 것 (POL-CYC-005, #338)
            source.rules.clear();
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, TODAY, Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            service.recalculatePet(1);
            assertThat(schedules.findById(1).orElseThrow().status()).isEqualTo(Schedule.Status.OPEN);
            assertThat(schedules.findById(1).orElseThrow().dueDate()).isEqualTo(TODAY);
        }

        @Test
        void 무지개다리가_되면_아직_오지_않은_주기는_VOID_지난_주기는_그대로() {
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2026, 10, 1), false, 70, TODAY));
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, LocalDate.of(2027, 1, 1), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            schedules.put(new Schedule(2, 1, ServiceType.GROOMING, null, LocalDate.of(2026, 11, 1), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            service.recalculatePet(1);
            assertThat(schedules.findById(1).orElseThrow().status()).isEqualTo(Schedule.Status.VOID);
            assertThat(schedules.findById(2).orElseThrow().status()).isEqualTo(Schedule.Status.OPEN);
        }

        @Test
        void 다시_계산한_예정일이_지난_날짜면_오늘로_올리고_누락이_생기지_않는다() {
            // (2) 프로필 바뀜: 미래 주기의 새 예정일이 과거로 나옴 (기록 없음, 등록일도 과거)
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2020, 1, 1), true, 70, LocalDate.of(2026, 1, 1)));
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, LocalDate.of(2027, 1, 1), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            // (1) 규칙 활성화: 열린 주기가 없는 새 종류의 예정일이 과거로 나옴 (오래전 기록)
            long newType = 60L;
            source.rules.put(newType, RABIES_RULES);
            source.visits.add(new VisitInfo(40, 1, ServiceType.VACCINE, newType, LocalDate.of(2021, 1, 1)));

            service.recalculatePet(1);

            assertThat(schedules.findById(1).orElseThrow().dueDate()).isEqualTo(TODAY);
            assertThat(open(1, ServiceType.VACCINE, newType).dueDate()).isEqualTo(TODAY);
            new MissJudgementJob(schedules, CycleFakes.clockAt(TODAY.plusDays(1))).run();
            assertThat(schedules.rows).allMatch(s -> s.missedAt() == null);
        }

        @Test
        void 규칙_저장_뒤에는_쓰는_아이_모두_다시_계산한다() {
            source.pets.put(2L, new PetProfile(2, LocalDate.of(2026, 10, 1), true, 70, TODAY));
            source.pets.put(3L, new PetProfile(3, LocalDate.of(2026, 10, 1), false, 70, TODAY));
            service.recalculateByRule();
            assertThat(schedules.findOpenByPet(1)).hasSize(1); // 광견병 (미용 기록 없음)
            assertThat(schedules.findOpenByPet(2)).hasSize(1);
            assertThat(schedules.findOpenByPet(3)).isEmpty();
        }

        @Test
        void 규칙_저장_한_번에_규칙과_선택_접종은_한_번만_읽는다() {
            source.pets.put(2L, new PetProfile(2, LocalDate.of(2026, 10, 1), true, 70, TODAY));
            source.pets.put(3L, new PetProfile(3, LocalDate.of(2026, 10, 1), true, 70, TODAY));
            source.ruleReads = 0;
            source.selectiveReads = 0;

            assertThat(service.recalculateByRule()).isEqualTo(3);

            assertThat(source.ruleReads).isEqualTo(1);
            assertThat(source.selectiveReads).isEqualTo(1);
            assertThat(schedules.findOpen(3, ServiceType.VACCINE, RABIES)).isPresent(); // 미용은 미용 기록이 있어야 열린다 (POL-CYC-002)
        }

        @Test
        void 규칙_다시_계산은_아이마다_묻지_않고_같은_미용_주기는_다시_쓰지_않는다_616() {
            source.pets.put(2L, new PetProfile(2, LocalDate.of(2026, 10, 1), true, 70, TODAY));
            source.visits.add(new VisitInfo(60, 2, ServiceType.GROOMING, null, TODAY.minusDays(10)));
            service.recalculateByRule(); // 아이 2의 미용 주기가 처음 저장된다
            source.perPetReads = 0;
            schedules.groomIntervalWrites = 0;

            service.recalculateByRule();

            assertThat(source.perPetReads).isZero();
            assertThat(schedules.groomIntervalWrites).isZero(); // 이미 같은 값 (아이 1은 비어 있고 그대로 비어 있음)
            assertThat(open(2, ServiceType.GROOMING, null).dueDate()).isEqualTo(TODAY.minusDays(10).plusDays(70));
        }

        @Test
        void 미용_주기_두_칸이_어긋난_아이는_계산값이_비어도_다시_써서_바로잡는다_621() {
            source.brokenGroom.add(1L); // 아이 1: 미용 기록 없음, days만 남은 행
            schedules.groomIntervalWrites = 0;

            service.recalculateByRule();

            assertThat(schedules.groomIntervalWrites).isEqualTo(1);
            assertThat(schedules.groomIntervals).containsEntry(1L, null);
        }

        @Test
        void 앱을_켤_때_마이그레이션으로_바뀐_규칙을_이미_있는_아이에게_반영한다() {
            // V4 전: 광견병 첫 예정 생후 90일로 열린 주기 (2026-10-01 + 90 = 2026-12-30), 종합백신 규칙 없음
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, LocalDate.of(2026, 12, 30), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            // V4 뒤: 광견병 112일, 종합백신 2행
            long dhppl = 1L;
            source.rules.put(RABIES, List.of(new VaccineRule(PRIMARY, 112, 365, 365, 1), new VaccineRule(BOOSTER, 365, null, 365, null)));
            source.rules.put(dhppl, List.of(new VaccineRule(PRIMARY, 42, 365, 14, 5), new VaccineRule(BOOSTER, 365, null, 365, null)));

            new RuleRecalculationOnStartup(service, new MissJudgementJob(schedules, CycleFakes.clockAt(TODAY))).run(null);

            assertThat(schedules.findById(1).orElseThrow().dueDate()).isEqualTo(LocalDate.of(2027, 1, 21));
            // 기록 없는 새 종류: 첫 예정(생후 42일 = 11-12)이 등록일(오늘)보다 이르면 등록일
            assertThat(open(1, ServiceType.VACCINE, dhppl).dueDate()).isEqualTo(TODAY);

            int rows = schedules.rows.size();
            new RuleRecalculationOnStartup(service, new MissJudgementJob(schedules, CycleFakes.clockAt(TODAY))).run(null); // 다시 켜도 바뀌는 것이 없다
            assertThat(schedules.rows).hasSize(rows);
            assertThat(schedules.findById(1).orElseThrow().dueDate()).isEqualTo(LocalDate.of(2027, 1, 21));
        }

        @Test
        void 앱을_켤_때_꺼져_있던_날의_누락_판정을_원래_판정일로_보충한다() {
            // #319: 0시에 꺼져 있어 판정이 빠진 주기. 예정 TODAY-20, 기준 14 → 원래 판정일 TODAY-5
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, TODAY.minusDays(20), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            RuleRecalculationOnStartup startup = new RuleRecalculationOnStartup(service,
                    new MissJudgementJob(schedules, CycleFakes.clockAt(TODAY)));

            startup.run(null);
            assertThat(schedules.findById(1).orElseThrow().missedAt()).isEqualTo(TODAY.minusDays(5));

            startup.run(null); // 다시 켜도 같은 값
            assertThat(schedules.findById(1).orElseThrow().missedAt()).isEqualTo(TODAY.minusDays(5));
        }

        @Test
        void 프로필_바뀜_이벤트를_들으면_다시_계산한다() {
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, LocalDate.of(2027, 1, 1), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            new CycleEventListener(service).onPetProfileChanged(new com.dadayiksun.crm.customer.domain.PetProfileChangedEvent(1L));
            assertThat(schedules.findById(1).orElseThrow().dueDate()).isEqualTo(LocalDate.of(2026, 12, 30));
        }

        @Test
        void 미용_기록_없는_아이의_아직_오지_않은_열린_미용_주기는_다시_계산때_VOID() {
            // #338: 예전 규칙으로 기록 없이 열린 미용 주기. 지난 주기(판정 · 통계)는 그대로
            schedules.put(new Schedule(1, 1, ServiceType.GROOMING, null, TODAY.plusDays(20), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            service.recalculatePet(1);
            assertThat(schedules.findById(1).orElseThrow().status()).isEqualTo(Schedule.Status.VOID);

            schedules.put(new Schedule(2, 2, ServiceType.GROOMING, null, TODAY.minusDays(20), Schedule.Status.OPEN,
                    14, null, null, null, LocalDate.of(2026, 11, 20), "NONE", 0, null));
            source.pets.put(2L, new PetProfile(2, LocalDate.of(2026, 10, 1), true, 70, TODAY));
            service.recalculatePet(2);
            assertThat(schedules.findById(2).orElseThrow().status()).isEqualTo(Schedule.Status.OPEN);
        }

        @Test
        void 예정일이_오늘인_주기는_규칙을_바꿔도_다시_계산하지_않는다() {
            // POL-CYC-005 '오늘은 이미 온 것' (#328 · #338): 오늘 탭 대상이 바뀌지 않게
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, TODAY, Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            service.recalculatePet(1);
            assertThat(schedules.findById(1).orElseThrow().dueDate()).isEqualTo(TODAY);
            assertThat(schedules.findById(1).orElseThrow().status()).isEqualTo(Schedule.Status.OPEN);
        }

        @Test
        void 설정을_바꿔도_이미_열린_주기의_기준은_그대로() {
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, LocalDate.of(2027, 1, 1), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            source.visits.add(new VisitInfo(90, 1, ServiceType.GROOMING, null, TODAY.minusDays(10))); // 미용 다니는 아이
            new CycleService(schedules, source, CycleFakes.settings(21), CycleFakes.clockAt(TODAY)).recalculatePet(1);
            assertThat(schedules.findById(1).orElseThrow().missThresholdDays()).isEqualTo(14);
            assertThat(open(1, ServiceType.GROOMING, null).missThresholdDays()).isEqualTo(21); // 새로 연 주기만 새 기준
        }
    }

    @Nested
    @DisplayName("선택 접종은 기록이 있는 아이만 예정 (#204, 접종 규칙 표 2장 8번)")
    class Selective {

        static final long CORONA = 2L;
        static final long HEARTWORM = 6L;

        @BeforeEach
        void rules() {
            // 생후 2026-10-01, 오늘(11-25) 등록
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2026, 10, 1), true, 70, TODAY));
            source.rules.put(CORONA, List.of(new VaccineRule(PRIMARY, 42, 365, 14, 2), new VaccineRule(BOOSTER, 365, null, 365, null)));
            source.rules.put(HEARTWORM, List.of(new VaccineRule(com.dadayiksun.crm.cycle.domain.VaccinePhase.PREVENTIVE, 56, null, 30, null)));
            source.selective.add(CORONA); // 주요 접종 아님 · PREVENTIVE 없음
        }

        private void coronaVisit(long id, LocalDate date) {
            source.visits.add(new VisitInfo(id, 1, ServiceType.VACCINE, CORONA, date));
        }

        @Test
        void 기록_없는_아이를_등록하면_선택_접종_예정은_없고_주요_접종_예방은_있다() {
            service.createInitialSchedules(1);
            assertThat(schedules.findOpen(1, ServiceType.VACCINE, CORONA)).isEmpty();
            assertThat(schedules.findOpen(1, ServiceType.VACCINE, RABIES)).isPresent();
            assertThat(schedules.findOpen(1, ServiceType.VACCINE, HEARTWORM)).isPresent(); // 예방은 모든 아이
            assertThat(schedules.findOpen(1, ServiceType.GROOMING, null)).isEmpty(); // 미용은 기록 있는 아이만 (#338)
        }

        @Test
        void 선택_접종을_한_번_맞으면_그_종류의_다음_예정이_생긴다_K24_횟수_우선() {
            service.createInitialSchedules(1);
            coronaVisit(50, LocalDate.of(2026, 11, 20)); // 생후 50일, 기초 2회 중 1회
            service.onVisitRecorded(50);
            assertThat(open(1, ServiceType.VACCINE, CORONA).dueDate()).isEqualTo(LocalDate.of(2026, 12, 4)); // + 14일
        }

        @Test
        void 다시_계산해도_기록_있는_아이는_예정을_두고_기록_없는_아이는_만들지_않는다() {
            source.pets.put(2L, new PetProfile(2, LocalDate.of(2026, 10, 1), true, 70, TODAY));
            coronaVisit(50, LocalDate.of(2026, 11, 20));
            service.recalculateByRule();
            assertThat(open(1, ServiceType.VACCINE, CORONA).dueDate()).isEqualTo(LocalDate.of(2026, 12, 4));
            assertThat(schedules.findOpen(2, ServiceType.VACCINE, CORONA)).isEmpty();
            assertThat(schedules.findOpen(2, ServiceType.VACCINE, RABIES)).isPresent();
        }

        @Test
        void 기록이_모두_사라지면_아직_오지_않은_선택_접종_예정은_VOID() {
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, CORONA, LocalDate.of(2026, 12, 4), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            service.recalculatePet(1);
            assertThat(schedules.findById(1).orElseThrow().status()).isEqualTo(Schedule.Status.VOID);
        }
    }

    @Nested
    @DisplayName("누락 판정 작업 (K20)")
    class Job {

        @Test
        void 예정일_14일_뒤_당일은_누락이_아니고_다음_날_원래_판정일로_누락() {
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2025, 1, 1), true, 70, LocalDate.of(2025, 6, 1)));
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, LocalDate.of(2026, 11, 1), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            MissJudgementJob onDay15 = new MissJudgementJob(schedules, CycleFakes.clockAt(LocalDate.of(2026, 11, 15)));
            assertThat(onDay15.run()).isZero();

            // 하루 건너뛰고 17일에 돌아도 원래 판정일 16일
            MissJudgementJob late = new MissJudgementJob(schedules, CycleFakes.clockAt(LocalDate.of(2026, 11, 17)));
            assertThat(late.run()).isEqualTo(1);
            assertThat(schedules.findById(1).orElseThrow().missedAt()).isEqualTo(LocalDate.of(2026, 11, 16));
            assertThat(late.run()).isZero();
        }

        @Test
        void 무지개다리_아이의_지난_OPEN은_판정하지_않는다() {
            source.pets.put(1L, new PetProfile(1, LocalDate.of(2025, 1, 1), false, 70, LocalDate.of(2025, 6, 1)));
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, LocalDate.of(2026, 11, 1), Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            MissJudgementJob job = new MissJudgementJob(schedules, CycleFakes.clockAt(LocalDate.of(2026, 11, 20)));
            assertThat(job.run()).isZero();
            assertThat(schedules.findById(1).orElseThrow().missedAt()).isNull();
        }
    }

    @Nested
    @DisplayName("C12 연락 상태 인터페이스")
    class Contact {

        @Test
        void 정해진_값만_받는다() {
            schedules.put(new Schedule(1, 1, ServiceType.VACCINE, RABIES, TODAY, Schedule.Status.OPEN,
                    14, null, null, null, null, "NONE", 0, null));
            ScheduleContactUpdater updater = new ScheduleContactUpdater(schedules);
            TransactionSynchronizationManager.setActualTransactionActive(true);
            try {
                updater.update(1, ContactState.NO_ANSWER, 1, TODAY.plusDays(1));
                assertThat(schedules.findById(1).orElseThrow().contactState()).isEqualTo("NO_ANSWER");
                assertThatThrownBy(() -> updater.update(1, null, 0, null)).isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> updater.update(1, ContactState.BOOKED, -1, null)).isInstanceOf(IllegalArgumentException.class);
            } finally {
                TransactionSynchronizationManager.setActualTransactionActive(false);
            }
        }
    }
}
