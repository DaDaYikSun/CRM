package com.dadayiksun.crm.cycle.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.cycle.domain.GroomInterval;
import com.dadayiksun.crm.cycle.domain.GroomIntervalBasis;
import com.dadayiksun.crm.cycle.domain.PetProfile;
import com.dadayiksun.crm.cycle.domain.Schedule;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.support.RealDbTest;

/**
 * 규칙 다시 계산이 한 번에 읽는 쿼리를 실제 MySQL로 본다 (#616). 쓰는(ACTIVE) 아이만 읽고, 무지개다리 아이 · 닫힌 주기는 빠진다.
 * 전체를 읽는 쿼리라 결과에서 이 테스트가 만든 아이만 골라 본다.
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class CycleBatchReadDbTest extends RealDbTest {

    @Autowired
    private CycleSourceQuery source;
    @Autowired
    private ScheduleRepository schedules;

    private final LocalDate day = LocalDate.of(2026, 11, 2);

    @Test
    void 쓰는_아이의_정보와_방문일만_아이_오래된_순으로_읽는다() {
        long desk = staff("데스크다");
        long g = guardian(desk, "OK");
        long active = pet(g, "보리", desk);
        long gone = pet(g, "구름", desk);
        groomingVisit(active, day, desk);
        groomingVisit(active, day.minusDays(30), desk);
        groomingVisit(gone, day, desk);
        rainbow(gone);

        List<PetProfile> profiles = source.activePets().stream().map(CycleSourceQuery.ActivePet::profile)
                .filter(p -> p.petId() == active || p.petId() == gone).toList();
        assertThat(profiles).extracting(PetProfile::petId).containsExactly(active);
        assertThat(profiles.get(0).birthDate()).isEqualTo(LocalDate.of(2023, 5, 2));

        List<CycleSourceQuery.VisitDate> visits = source.activePetVisitDates().stream()
                .filter(v -> v.petId() == active || v.petId() == gone).toList();
        assertThat(visits).extracting(CycleSourceQuery.VisitDate::visitDate).containsExactly(day.minusDays(30), day);
        assertThat(visits).allMatch(v -> v.petId() == active && v.serviceType() == ServiceType.GROOMING
                && v.vaccineTypeId() == null);
    }

    @Test
    void 쓰는_아이의_열린_주기와_저장된_미용_주기만_읽는다() {
        long desk = staff("데스크라");
        long g = guardian(desk, "OK");
        long active = pet(g, "콩이", desk);
        long noInterval = pet(g, "밤이", desk);
        long gone = pet(g, "솜이", desk);
        long halfSaved = pet(g, "별이", desk);
        long open = groomingSchedule(active, day.plusDays(20));
        long closed = vaccineSchedule(active, "DHPPL", day.minusDays(10), null);
        jdbc.update("UPDATE schedule SET status = 'VOID' WHERE schedule_id = ?", closed); // DONE은 완료 방문 · 완료일이 있어야 해서 (ck_schedule_done) VOID로
        groomingSchedule(gone, day.plusDays(20));
        schedules.saveGroomInterval(active, new GroomInterval(42, GroomIntervalBasis.MEDIAN));
        schedules.saveGroomInterval(gone, new GroomInterval(42, GroomIntervalBasis.MEDIAN));
        rainbow(gone);
        // 기준 칸만 빈 어긋난 행: 다시 계산 전체를 멈추지 않고 저장값 없음 + broken으로 알린다 (PR #621 CodeRabbit 리뷰)
        jdbc.update("UPDATE pet SET groom_interval_days = 35, groom_interval_basis = NULL WHERE pet_id = ?", halfSaved);

        List<Schedule> opened = schedules.findOpenOfActivePets().stream()
                .filter(s -> s.petId() == active || s.petId() == gone).toList();
        assertThat(opened).extracting(Schedule::scheduleId).containsExactly(open);

        // 저장된 미용 주기는 아이 정보와 같은 쿼리 한 번으로 읽는다. 비어 있으면 null, 무지개다리 아이는 빠진다
        var saved = new java.util.HashMap<Long, GroomInterval>();
        source.activePets().stream().filter(p -> p.profile().petId() == active || p.profile().petId() == noInterval
                || p.profile().petId() == gone || p.profile().petId() == halfSaved).forEach(p -> saved.put(p.profile().petId(), p.savedGroomInterval()));
        assertThat(saved).containsEntry(active, new GroomInterval(42, GroomIntervalBasis.MEDIAN));
        assertThat(saved).containsEntry(noInterval, null);
        assertThat(saved).containsEntry(halfSaved, null);
        assertThat(source.activePets()).filteredOn(p -> p.profile().petId() == active || p.profile().petId() == noInterval
                || p.profile().petId() == halfSaved).extracting(p -> p.profile().petId() + ":" + p.savedGroomIntervalBroken())
                .containsExactlyInAnyOrder(active + ":false", noInterval + ":false", halfSaved + ":true");
        assertThat(saved).doesNotContainKey(gone);
    }
}
