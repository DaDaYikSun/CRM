package com.dadayiksun.crm.dashboard.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.dashboard.domain.CustomerGroupRules;
import com.dadayiksun.crm.support.RealDbTest;

/** 고객 그룹 · 누락 위험 아이 조회를 실제 MySQL로 본다 (FR-DASH-006, 정책 2-9, #332). */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class CustomerGroupQueryDbTest extends RealDbTest {

    @Autowired
    private CustomerGroupQuery query;

    private final LocalDate today = LocalDate.of(2026, 12, 10);

    private void visits(long pet, long staff, LocalDate... days) {
        for (LocalDate d : days) {
            groomingVisit(pet, d, staff);
        }
    }

    @Test
    void 단골_일반_휴면을_정책_기준으로_세고_무지개다리_아이만_있는_보호자는_뺀다() {
        // 다른 DB 테스트가 남긴 행이 있어도 맞게, 넣기 전 값과의 차이로 본다
        CustomerGroupQuery.Groups base = query.groups(CustomerGroupRules.loyalRecentFrom(today),
                CustomerGroupRules.windowFrom(today), CustomerGroupRules.LOYAL_MIN_VISITS);
        long desk = staff("데스크가");
        // 단골: 최근 12개월 3번, 마지막이 6개월 안
        long loyal = guardian(desk, "OK");
        visits(pet(loyal, "단골이", desk), desk, today.minusDays(10), today.minusMonths(4), today.minusMonths(11));
        // 일반: 12개월 안 1번 (8개월 전)
        long regular1 = guardian(desk, "OK");
        visits(pet(regular1, "일반이", desk), desk, today.minusMonths(8));
        // 일반: 2번이라 단골이 아님
        long regular2 = guardian(desk, "OK");
        visits(pet(regular2, "일반투", desk), desk, today.minusDays(5), today.minusMonths(2));
        // 일반: 3번이지만 마지막이 7개월 전이라 단골이 아님
        long regular3 = guardian(desk, "OK");
        visits(pet(regular3, "일반삼", desk), desk, today.minusMonths(7), today.minusMonths(9), today.minusMonths(10));
        // 휴면: 마지막 방문이 12개월 넘음 / 방문 없음
        long dormant1 = guardian(desk, "OK");
        visits(pet(dormant1, "휴면이", desk), desk, today.minusMonths(13));
        pet(guardianWithNoVisit(desk), "휴면투", desk);
        // 무지개다리 아이만 있는 보호자: 방문이 있어도 세지 않는다 (POL-END-002)
        long rainbowOnly = guardian(desk, "OK");
        long rainbowPet = pet(rainbowOnly, "구름", desk);
        visits(rainbowPet, desk, today.minusDays(1), today.minusDays(2), today.minusDays(3));
        rainbow(rainbowPet);

        CustomerGroupQuery.Groups g = query.groups(CustomerGroupRules.loyalRecentFrom(today),
                CustomerGroupRules.windowFrom(today), CustomerGroupRules.LOYAL_MIN_VISITS);

        assertThat(g.loyal() - base.loyal()).isEqualTo(1);
        assertThat(g.regular() - base.regular()).isEqualTo(3);
        assertThat(g.dormant() - base.dormant()).isEqualTo(2); // 13개월 전 방문 + 방문 없음(아이 있음). 아이 없는 보호자는 세지 않는다
    }

    private long guardianWithNoVisit(long desk) {
        return guardian(desk, "OK");
    }

    @Test
    void 누락_이력이_있고_예정일이_지난_열린_주기가_있는_아이만_위험으로_센다() {
        long baseRisk = query.atRiskCount(today);
        long desk = staff("데스크나");
        long g = guardian(desk, "OK");
        // 위험: 누락 이력(접종 누락 판정) + 열린 미용 주기 예정일이 어제
        long risky = pet(g, "위험이", desk);
        vaccineSchedule(risky, "DHPPL", today.minusDays(60), today.minusDays(40));
        groomingSchedule(risky, today.minusDays(3));
        // 누락 이력 없음
        groomingSchedule(pet(g, "무사", desk), today.minusDays(5));
        // 누락 이력은 있지만 열린 주기 예정일이 아직 안 됨
        long future = pet(g, "여유", desk);
        vaccineSchedule(future, "DHPPL", today.minusDays(60), today.minusDays(40));
        groomingSchedule(future, today.plusDays(3));
        // 무지개다리 아이는 뺀다
        long rainbowPet = pet(g, "구름", desk);
        vaccineSchedule(rainbowPet, "DHPPL", today.minusDays(60), today.minusDays(40));
        groomingSchedule(rainbowPet, today.minusDays(2));
        rainbow(rainbowPet);

        assertThat(query.atRiskCount(today) - baseRisk).isEqualTo(1);
        var mine = query.atRisk(today, 1000).stream().filter(i -> i.petId() == risky).toList();
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).dueDate()).isEqualTo(today.minusDays(3));
        assertThat(mine.get(0).guardianName()).isNotBlank();
    }
}
