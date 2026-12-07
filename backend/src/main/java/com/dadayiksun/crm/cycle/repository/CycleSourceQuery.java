package com.dadayiksun.crm.cycle.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.dadayiksun.crm.cycle.domain.GroomInterval;
import com.dadayiksun.crm.cycle.domain.PetProfile;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.cycle.domain.VaccineRule;
import com.dadayiksun.crm.cycle.domain.VisitInfo;

/**
 * 계산에 필요한 값을 읽는 조회 전용 쿼리. 쓰지 않는다.
 * pet · coat_type(customer) · visit(visit)은 주인이 아직 Reader를 만들지 않아 cycle 안 조회 쿼리로 읽는다 (#144 결정,
 * 다른 패키지 Entity · Repository는 import하지 않음, API 설계 4-1). 주인 Reader가 생기면 그쪽으로 바꾼다.
 * vaccine_type · vaccine_rule은 cycle 규칙이다.
 */
public interface CycleSourceQuery {

    Optional<PetProfile> petProfile(long petId);

    /** 그 아이 · 서비스(· 접종 종류)의 방문 날짜, 오래된 순 */
    List<LocalDate> visitDates(long petId, ServiceType serviceType, Long vaccineTypeId);

    Optional<VisitInfo> visit(long visitId);

    /** 규칙 다시 계산용: 쓰는(ACTIVE) 아이 모두를 쿼리 한 번으로, pet_id 순 (#616 한 번에 읽기) */
    List<ActivePet> activePets();

    /**
     * 규칙 다시 계산이 읽는 아이 한 마리 (DTO). 계산 값과 저장된 개인 미용 주기를 같은 행에서 읽는다 (#616).
     * savedGroomInterval은 cycle이 채우는 pet.groom_interval_* 칸이고, 비어 있으면 null (DB 설계 5-1).
     * savedGroomIntervalBroken: 두 칸 중 하나만 찬 어긋난 행. 미리 읽은 값과 비교하지 말고 다시 써서 바로잡는다 (PR #621 리뷰)
     */
    record ActivePet(PetProfile profile, GroomInterval savedGroomInterval, boolean savedGroomIntervalBroken) {
    }

    /** 규칙 다시 계산용: 쓰는 아이 모두의 방문 날짜, 아이 · 오래된 순 (#616 한 번에 읽기) */
    List<VisitDate> activePetVisitDates();

    record VisitDate(long petId, ServiceType serviceType, Long vaccineTypeId, LocalDate visitDate) {
    }

    /** 쓰는 접종 종류(is_active)별 쓰는 규칙 행. 규칙이 없는 종류는 빠진다 (예정을 만들지 않음) */
    Map<Long, List<VaccineRule>> activeRulesByType();

    /**
     * 선택 접종 종류 (#204, 접종 규칙 표 2장 8번): 기록이 있는 아이에게만 예정을 만든다.
     * 가정: 주요 접종이 아니고(is_major = 0) 규칙에 PREVENTIVE 단계 행이 하나도 없는 종류 (코로나 장염 · 켄넬코프 · 인플루엔자).
     * PREVENTIVE 행은 쓰는지(is_active)와 상관없이 본다 (행을 꺼도 분류가 바뀌지 않게).
     * 심장사상충 · 구충제(PREVENTIVE)와 주요 접종은 빠진다. vaccine_type에 칸을 더할지는 #175에서 다시 정한다.
     */
    Set<Long> selectiveTypeIds();
}
