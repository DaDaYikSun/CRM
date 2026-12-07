package com.dadayiksun.crm.cycle.service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.cycle.domain.PetProfile;
import com.dadayiksun.crm.cycle.domain.Schedule;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.cycle.domain.VaccineProgress;
import com.dadayiksun.crm.cycle.domain.VaccineRule;
import com.dadayiksun.crm.cycle.repository.CycleSourceQuery;
import com.dadayiksun.crm.cycle.repository.ScheduleRepository;

/**
 * C4 Reader: 아이의 예정 일정 (아이 상세 · 보호자 상세 · 리포트 조립 자리, 방문 저장 출력이 읽는다).
 * 저장된 값만 준다. 누락은 missedAt으로만 본다 (T13).
 */
@Service
@Transactional(readOnly = true)
public class CycleQueryService {

    private final ScheduleRepository schedules;
    private final CycleSourceQuery source;
    private final KstClock clock;

    public CycleQueryService(ScheduleRepository schedules, CycleSourceQuery source, KstClock clock) {
        this.schedules = schedules;
        this.source = source;
        this.clock = clock;
    }

    /**
     * 접종 종류별 진행 (아이 상세 카드, FR-CUS-009, #443). 규칙이 없는 종류는 빠진다.
     * 접종 기록 날짜와 규칙 행만 세고 예정일 · 누락은 다시 계산하지 않는다 (K17).
     */
    public Map<Long, VaccineProgress> vaccineProgress(long petId, Collection<Long> vaccineTypeIds) {
        Map<Long, VaccineProgress> result = new LinkedHashMap<>();
        if (vaccineTypeIds.isEmpty()) {
            return result;
        }
        var birthDate = source.petProfile(petId).map(PetProfile::birthDate).orElse(null);
        Map<Long, List<VaccineRule>> rules = source.activeRulesByType();
        int year = clock.today().getYear();
        for (Long typeId : vaccineTypeIds) {
            List<VaccineRule> rows = rules.get(typeId);
            if (rows != null) {
                result.put(typeId, VaccineProgress.of(birthDate, rows,
                        source.visitDates(petId, ServiceType.VACCINE, typeId), year));
            }
        }
        return result;
    }

    /** 아이의 모든 주기, 예정일 순 */
    public List<Schedule> findSchedules(long petId) {
        return schedules.findByPet(petId);
    }

    /** 진행 중(OPEN) 주기만 */
    public List<Schedule> findOpenSchedules(long petId) {
        return schedules.findOpenByPet(petId);
    }
}
