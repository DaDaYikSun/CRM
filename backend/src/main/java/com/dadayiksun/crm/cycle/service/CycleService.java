package com.dadayiksun.crm.cycle.service;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.setting.SettingKey;
import com.dadayiksun.crm.common.setting.SettingService;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.cycle.domain.GroomInterval;
import com.dadayiksun.crm.cycle.domain.MissJudgement;
import com.dadayiksun.crm.cycle.domain.PetProfile;
import com.dadayiksun.crm.cycle.domain.Schedule;
import com.dadayiksun.crm.cycle.domain.SchedulePlanner;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.cycle.domain.VaccineRule;
import com.dadayiksun.crm.cycle.domain.VisitInfo;
import com.dadayiksun.crm.cycle.repository.CycleSourceQuery;
import com.dadayiksun.crm.cycle.repository.ScheduleRepository;

/**
 * C4 예정일 계산 · 다시 계산 · 방문 완료 (FR-CYC-001~004, DB 설계 5-1).
 * 부르는 쪽의 트랜잭션 안에서 돈다 (이벤트는 같은 트랜잭션에서 듣는다, API 설계 4-1).
 *
 * <ul>
 *   <li>새 주기를 만들 때 그때의 누락 기준(MISS_THRESHOLD_DAYS)을 행에 복사한다. 설정을 바꿔도 이미 열린 주기는 그대로 (POL-MISS-001)</li>
 *   <li>다시 계산은 예정일이 오늘보다 뒤인 OPEN 행만 고친다 (오늘은 이미 온 것, POL-CYC-005, #338). 지난 행 · 누락 판정 · 완료 행은 그대로 (POL-CYC-005).
 *       다시 계산한 예정일이 지난 날짜면 오늘로 올린다 (PR #202 리뷰 결정)</li>
 *   <li>규칙이 없어진 접종 종류 · 무지개다리 아이의 아직 오지 않은 OPEN 행은 VOID (DB 설계 5-1)</li>
 * </ul>
 */
@Service
@Transactional
public class CycleService {

    private final ScheduleRepository schedules;
    private final CycleSourceQuery source;
    private final SettingService settings;
    private final KstClock clock;

    public CycleService(ScheduleRepository schedules, CycleSourceQuery source, SettingService settings, KstClock clock) {
        this.schedules = schedules;
        this.source = source;
        this.settings = settings;
        this.clock = clock;
    }

    /** '아이 등록됨' 뒤 첫 예정 일정 (접종 종류마다. 미용은 미용 기록이 있을 때만, POL-CYC-002) */
    public void createInitialSchedules(long petId) {
        source.petProfile(petId).filter(PetProfile::active).ifPresent(pet -> plan(pet, false, null, loadRules(), live(petId)));
    }

    /**
     * '방문 기록됨' 뒤: 같은 아이 · 서비스(· 종류)의 OPEN 주기를 완료하고 다음 주기를 연다.
     * 완료 때 missed_at은 K20 · T16: 기준 안이면 지우고, 기준 밖인데 비었으면 원래 판정일로 채운다.
     */
    public VisitOutcome onVisitRecorded(long visitId) {
        VisitInfo visit = source.visit(visitId)
                .orElseThrow(() -> new IllegalStateException("방문 기록이 없다: " + visitId));
        List<Schedule> history = schedules.findByPet(visit.petId()).stream()
                .filter(s -> s.serviceType() == visit.serviceType() && Objects.equals(s.vaccineTypeId(), visit.vaccineTypeId()))
                .toList();

        // 같은 방문으로 다시 불리면 아무것도 하지 않는다. 그 방문이 완료한 주기(done_visit_id)나
        // 그 방문이 연 주기(opened_by_visit_id, V3)가 있으면 이미 처리했다 (열린 주기가 없던 방문도 알아본다, PR #202 리뷰)
        Optional<Schedule> done = history.stream().filter(s -> Objects.equals(s.doneVisitId(), visitId)).findFirst();
        if (done.isPresent()) {
            return new VisitOutcome(done.get().scheduleId(), openId(visit));
        }
        if (history.stream().anyMatch(s -> Objects.equals(s.openedByVisitId(), visitId))) {
            return new VisitOutcome(null, openId(visit));
        }
        // 방문일이 이미 완료된 주기의 완료일 이하이면 그 주기에 속한 늦은 입력 · 같은 날 두 번 입력이다.
        // 다음 주기는 건드리지 않는다. 완료일보다 이르고 그 주기의 기준 안이면 완료를 이 방문으로 옮긴다:
        // 완료 방문 · 완료일 · gap_days를 이 방문 값으로, 판정은 지운다 (T16, DB 설계 5-1, #270 '가장 이른 방문').
        // 기준 밖 늦은 입력 · 같은 날 두 번은 아무것도 바꾸지 않는다. 전환은 contact가 이 방문으로 다시 정한다 (C14)
        Optional<Schedule> belongsTo = history.stream()
                .filter(s -> s.status() == Schedule.Status.DONE && !visit.visitDate().isAfter(s.doneDate()))
                .min(Comparator.comparing(Schedule::doneDate));
        if (belongsTo.isPresent()) {
            Schedule s = belongsTo.get();
            Long moved = null;
            // 그 주기를 연 방문보다 뒤인 방문만 옮긴다. 앞 주기의 완료를 앞으로 옮긴 뒤 들어온 그 사이 방문이
            // 다음 주기를 연 방문보다 이르게 그 주기를 완료하지 않게 (PR #287 리뷰). 그런 방문은 앞 주기의 늦은 중복 입력이다
            boolean afterOpener = s.openedByVisitId() == null || source.visit(s.openedByVisitId())
                    .map(opener -> visit.visitDate().isAfter(opener.visitDate())).orElse(true);
            if (afterOpener && visit.visitDate().isBefore(s.doneDate())
                    && MissJudgement.isWithinThreshold(visit.visitDate(), s.dueDate(), s.missThresholdDays())) {
                schedules.moveDoneTo(s.scheduleId(), visitId, visit.visitDate(),
                        MissJudgement.gapDays(s.dueDate(), visit.visitDate()));
                moved = s.scheduleId();
            }
            // 늦게 들어온 접종 기록으로 횟수가 바뀌면 다음 예정일도 바뀐다: 아직 오지 않은 예정일만 다시 계산 (FR-CYC-003)
            recalculatePet(visit.petId());
            return new VisitOutcome(moved, openId(visit));
        }
        // 열린 주기가 없을 때 들어온 방문이 연 주기도 같다: 그 방문일 이하의 다른 방문(같은 날 두 번 · 늦은 입력)은
        // 방금 연 주기를 닫지 않고 아직 오지 않은 예정일만 다시 계산한다 (PR #202 리뷰)
        boolean beforeOpener = history.stream()
                .filter(s -> s.status() == Schedule.Status.OPEN && s.openedByVisitId() != null)
                .flatMap(s -> source.visit(s.openedByVisitId()).stream())
                .anyMatch(opener -> !visit.visitDate().isAfter(opener.visitDate()));
        if (beforeOpener) {
            recalculatePet(visit.petId());
            return new VisitOutcome(null, openId(visit));
        }

        Optional<Schedule> open = schedules.findOpen(visit.petId(), visit.serviceType(), visit.vaccineTypeId());
        Long completed = null;
        if (open.isPresent()) {
            Schedule s = open.get();
            LocalDate missedAt = MissJudgement.missedAtOnCompletion(s.dueDate(), s.missThresholdDays(),
                    visit.visitDate(), s.missedAt()).orElse(null);
            // 동시에 다른 방문이 먼저 완료했으면 바뀐 행이 없다. 이 방문이 완료한 것으로 돌려주지 않는다 (PR #202 리뷰)
            if (schedules.complete(s.scheduleId(), visitId, visit.visitDate(),
                    MissJudgement.gapDays(s.dueDate(), visit.visitDate()), missedAt)) {
                completed = s.scheduleId();
            }
        }
        source.petProfile(visit.petId()).filter(PetProfile::active).ifPresent(pet -> plan(pet, false, visit, loadRules(), live(visit.petId())));
        return new VisitOutcome(completed, openId(visit));
    }

    private Long openId(VisitInfo visit) {
        return schedules.findOpen(visit.petId(), visit.serviceType(), visit.vaccineTypeId())
                .map(Schedule::scheduleId).orElse(null);
    }

    /** '프로필 바뀜' 뒤: 아직 오지 않은 예정일만 다시 계산 (POL-CYC-005) */
    public void recalculatePet(long petId) {
        Optional<PetProfile> profile = source.petProfile(petId);
        if (profile.isEmpty()) {
            return;
        }
        PetProfile pet = profile.get();
        if (!pet.active()) {
            LocalDate today = clock.today();
            schedules.findOpenByPet(petId).stream()
                    .filter(s -> !s.dueDate().isBefore(today))
                    .forEach(s -> schedules.voidSchedule(s.scheduleId()));
            return;
        }
        plan(pet, true, null, loadRules(), live(petId));
    }

    /**
     * 규칙 저장 뒤: 쓰는 아이 모두 다시 계산하고 그 수를 돌려준다 (#144 남은 질문 2: 저장 요청 안에서 한다, 400마리 규모).
     * 규칙 · 선택 접종 · 누락 기준은 아이마다 같으니 한 번만 읽는다 (#330, PR #239 리뷰).
     * 아이 정보 · 방문일 · 열린 주기도 아이마다 묻지 않고 종류별로 한 번에 읽어 아이별로 나눈다 (#616: 394마리에 쿼리 약 7,500번).
     * 아이는 저장된 미용 주기까지 쿼리 한 번으로 DTO({@link CycleSourceQuery.ActivePet})에 담아 읽는다.
     * 계산 결과는 아이 한 마리 다시 계산과 같다: 같은 plan을 읽는 자리만 바꿔 부른다
     */
    public int recalculateByRule() {
        Rules rules = loadRules();
        List<CycleSourceQuery.ActivePet> pets = source.activePets();
        Map<Long, List<CycleSourceQuery.VisitDate>> visitsByPet = source.activePetVisitDates().stream()
                .collect(Collectors.groupingBy(CycleSourceQuery.VisitDate::petId));
        Map<Long, List<Schedule>> openByPet = schedules.findOpenOfActivePets().stream()
                .collect(Collectors.groupingBy(Schedule::petId));
        for (CycleSourceQuery.ActivePet active : pets) {
            PetProfile pet = active.profile();
            // 미용 주기 두 칸이 어긋난 아이는 한 마리 다시 계산처럼 읽고 언제나 써서 두 칸을 함께 바로잡는다 (PR #621 리뷰)
            PetData data = active.savedGroomIntervalBroken() ? live(pet.petId())
                    : preloaded(pet.petId(), visitsByPet.getOrDefault(pet.petId(), List.of()),
                            openByPet.getOrDefault(pet.petId(), List.of()), active.savedGroomInterval());
            plan(pet, true, null, rules, data);
        }
        return pets.size();
    }

    /**
     * 아이 한 마리를 계산할 때 읽고 쓰는 자리 (#616). 한 마리 계산은 그때 DB에서({@link #live}),
     * 규칙 다시 계산은 미리 한 번에 읽은 값에서({@link #preloaded}) 읽는다.
     * 미리 읽은 열린 주기는 계산 중에 다시 읽지 않는다: plan은 종류마다 한 번만 보고, 바꾼 행을 같은 종류로 다시 찾지 않는다
     */
    private interface PetData {
        List<LocalDate> visitDates(ServiceType service, Long typeId);

        Optional<Schedule> findOpen(ServiceType service, Long typeId);

        List<Schedule> openSchedules();

        void saveGroomInterval(GroomInterval interval);
    }

    private PetData live(long petId) {
        return new PetData() {
            public List<LocalDate> visitDates(ServiceType service, Long typeId) {
                return source.visitDates(petId, service, typeId);
            }

            public Optional<Schedule> findOpen(ServiceType service, Long typeId) {
                return schedules.findOpen(petId, service, typeId);
            }

            public List<Schedule> openSchedules() {
                return schedules.findOpenByPet(petId);
            }

            public void saveGroomInterval(GroomInterval interval) {
                schedules.saveGroomInterval(petId, interval);
            }
        };
    }

    private PetData preloaded(long petId, List<CycleSourceQuery.VisitDate> visits, List<Schedule> open, GroomInterval saved) {
        return new PetData() {
            public List<LocalDate> visitDates(ServiceType service, Long typeId) {
                return visits.stream()
                        .filter(v -> v.serviceType() == service && Objects.equals(v.vaccineTypeId(), typeId))
                        .map(CycleSourceQuery.VisitDate::visitDate).toList();
            }

            public Optional<Schedule> findOpen(ServiceType service, Long typeId) {
                return open.stream()
                        .filter(s -> s.serviceType() == service && Objects.equals(s.vaccineTypeId(), typeId)).findFirst();
            }

            public List<Schedule> openSchedules() {
                return open;
            }

            public void saveGroomInterval(GroomInterval interval) {
                if (!Objects.equals(saved, interval)) { // 같은 값이면 쓰지 않는다 (#616)
                    schedules.saveGroomInterval(petId, interval);
                }
            }
        };
    }

    /** 아이 계산에 쓰는 공통 값: 종류별 규칙, 선택 접종 종류, 새 주기에 복사할 누락 기준 (POL-MISS-001) */
    private record Rules(Map<Long, List<VaccineRule>> byType, Set<Long> selective, int threshold) {
    }

    private Rules loadRules() {
        return new Rules(source.activeRulesByType(), source.selectiveTypeIds(),
                settings.getInt(SettingKey.MISS_THRESHOLD_DAYS));
    }

    /**
     * 열린 주기가 없는 종류는 새로 열고, recalc이면 아직 오지 않은 OPEN 행의 예정일을 고친다.
     * visit이 있으면 그 방문의 서비스 · 종류로 새로 여는 주기에 opened_by_visit_id를 남긴다.
     */
    private void plan(PetProfile pet, boolean recalc, VisitInfo visit, Rules rules, PetData data) {
        LocalDate today = clock.today();
        int threshold = rules.threshold();
        Map<Long, List<VaccineRule>> rulesByType = rules.byType();
        Set<Long> selective = rules.selective();

        for (Map.Entry<Long, List<VaccineRule>> e : rulesByType.entrySet()) {
            Long typeId = e.getKey();
            List<LocalDate> doses = data.visitDates(ServiceType.VACCINE, typeId);
            // 선택 접종은 그 종류의 접종 기록이 있는 아이만 예정한다 (#204, 접종 규칙 표 2장 8번).
            // 기록이 없으면 예정일 없음: 새로 열지 않고, 다시 계산이면 아직 오지 않은 열린 주기를 VOID한다
            // 고양이 · 기타는 접종 예정을 만들지 않는다: 새로 열지 않고, 다시 계산이면 아직 오지 않은 열린 주기를 VOID (#414)
            Optional<LocalDate> due = !pet.vaccinePlanned() || selective.contains(typeId) && doses.isEmpty()
                    ? Optional.empty()
                    : SchedulePlanner.nextVaccineDue(pet, e.getValue(), doses);
            apply(pet.petId(), data, ServiceType.VACCINE, typeId, due, threshold, today, recalc, openerOf(visit, ServiceType.VACCINE, typeId));
        }
        if (recalc) {
            // 규칙이 없어진(또는 쓰지 않는) 접종 종류의 아직 오지 않은 주기
            data.openSchedules().stream()
                    .filter(s -> s.serviceType() == ServiceType.VACCINE && !rulesByType.containsKey(s.vaccineTypeId()))
                    .filter(s -> s.dueDate().isAfter(today)) // 예정일이 오늘이면 이미 온 것 (POL-CYC-005, #338)
                    .forEach(s -> schedules.voidSchedule(s.scheduleId()));
        }

        List<LocalDate> grooms = data.visitDates(ServiceType.GROOMING, null);
        SchedulePlanner.GroomPlan groom = SchedulePlanner.nextGroom(pet, grooms);
        // 미용 기록이 없으면 개인 미용 주기도 비운다: 예정이 없는데 주기만 보이지 않게 (정책 7-3, POL-CYC-002, #363)
        data.saveGroomInterval(grooms.isEmpty() ? null : groom.interval());
        // 미용 예정은 이 병원 미용 기록이 1회 이상인 아이만 (POL-CYC-002, #328 · #338). 기록이 없으면 새로 열지 않고,
        // 다시 계산이면 아직 오지 않은 열린 미용 주기를 VOID한다 (선택 접종 #204와 같음)
        apply(pet.petId(), data, ServiceType.GROOMING, null, grooms.isEmpty() ? Optional.empty() : Optional.of(groom.dueDate()),
                threshold, today, recalc, openerOf(visit, ServiceType.GROOMING, null));
    }

    private static Long openerOf(VisitInfo visit, ServiceType service, Long typeId) {
        return visit != null && visit.serviceType() == service && Objects.equals(visit.vaccineTypeId(), typeId)
                ? visit.visitId() : null;
    }

    private void apply(long petId, PetData data, ServiceType service, Long typeId, Optional<LocalDate> computed, int threshold,
                       LocalDate today, boolean recalc, Long openedByVisitId) {
        // 다시 계산이 지난 날짜를 내면 오늘로 올린다. 다시 계산으로 지나간 누락이 생기지 않게 (POL-CYC-005, PR #202 리뷰 결정)
        Optional<LocalDate> due = recalc ? computed.map(d -> d.isBefore(today) ? today : d) : computed;
        Optional<Schedule> open = data.findOpen(service, typeId);
        if (open.isEmpty()) {
            due.ifPresent(d -> schedules.insertOpen(petId, service, typeId, d, threshold, openedByVisitId));
            return;
        }
        Schedule s = open.get();
        if (!recalc || !s.dueDate().isAfter(today)) {
            return; // 지난 예정일 · 누락 판정 · 오늘 예정일은 그대로 (POL-CYC-005, 오늘은 이미 온 것 #328 · #338)
        }
        if (due.isEmpty()) {
            schedules.voidSchedule(s.scheduleId());
        } else if (!due.get().equals(s.dueDate())) {
            schedules.updateDueDate(s.scheduleId(), due.get());
        }
    }

    /** 방문 저장 출력의 completedScheduleId · nextSchedule 조립용 (API 설계 3-5) */
    public record VisitOutcome(Long completedScheduleId, Long nextScheduleId) {
    }
}
