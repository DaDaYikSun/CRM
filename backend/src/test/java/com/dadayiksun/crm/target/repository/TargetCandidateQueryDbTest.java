package com.dadayiksun.crm.target.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.support.RealDbTest;
import com.dadayiksun.crm.target.domain.TargetCandidate;

/**
 * 연락 대상 후보 조회의 '오늘 처리' 조인(일정별 오늘 기록 1건 고르기)을 실제 MySQL로 본다 (FR-TGT-004, #173, #325, #697).
 * 오늘 0시 이상 내일 0시 미만(한국 시간 저장) 기록 중 결과가 있는 행 먼저, 그중 가장 늦은 한 건, 같은 시각이면 ID가 큰 행.
 *
 * <p>결과가 없는 2일차 모의 발송 행이 더 늦어도 결과 있는 행을 고르는 경우(#326)는
 * {@link #결과_있는_행을_결과_없는_모의_발송_행보다_먼저_고른다()}가 본다.
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class TargetCandidateQueryDbTest extends RealDbTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final LocalDate WEEK_END = LocalDate.of(2026, 12, 6);

    @Autowired
    private TargetCandidateQuery query;

    @Test
    void 오늘_기록_중_가장_늦은_한_건의_직원_시간_결과를_보인다() {
        long early = staff("데스크가");
        long low = staff("데스크나");
        long high = staff("데스크다");
        long guardian = guardian(early, "OK");
        long pet = pet(guardian, "보리", early);

        long many = groomingSchedule(pet, TODAY);
        phoneContact(many, "BOOKED", TODAY.minusDays(1).atTime(23, 59, 59), early); // 어제 → 안 봄
        phoneContact(many, "NO_ANSWER", TODAY.atStartOfDay(), early);
        phoneContact(many, "NO_ANSWER", TODAY.atTime(15, 0), low);
        phoneContact(many, "REFUSED", TODAY.atTime(15, 0), high); // 같은 시각, ID가 더 큼 → 이 행
        phoneContact(many, "OTHER_HOSPITAL", TODAY.plusDays(1).atStartOfDay(), early); // 내일 0시 → 안 봄

        long yesterdayOnly = vaccineSchedule(pet, "DHPPL", TODAY, null);
        phoneContact(yesterdayOnly, "NO_ANSWER", TODAY.minusDays(1).atTime(18, 0), early);

        long midnightOnly = vaccineSchedule(pet, "RABIES", TODAY, null);
        phoneContact(midnightOnly, "BOOKED", TODAY.atStartOfDay(), early); // 오늘 0시 정각은 오늘

        long untouched = vaccineSchedule(pet, "KENNEL", WEEK_END, null);

        Map<Long, TargetCandidate> mine = query.findOpenCandidates(TODAY, WEEK_END).stream()
                .filter(c -> Set.of(many, yesterdayOnly, midnightOnly, untouched).contains(c.scheduleId()))
                .collect(Collectors.toMap(TargetCandidate::scheduleId, Function.identity()));

        assertThat(mine).containsOnlyKeys(many, yesterdayOnly, midnightOnly, untouched);
        assertThat(mine.get(many).lastToday()).isEqualTo(
                new TargetCandidate.TodayContact("데스크다", TODAY.atTime(15, 0), "PHONE", "REFUSED"));
        assertThat(mine.get(yesterdayOnly).lastToday()).isNull();
        assertThat(mine.get(midnightOnly).lastToday()).isEqualTo(
                new TargetCandidate.TodayContact("데스크가", TODAY.atStartOfDay(), "PHONE", "BOOKED"));
        assertThat(mine.get(untouched).lastToday()).isNull();
    }

    /** 결과가 비어 있는 2일차 모의 발송 행이 더 늦거나 ID가 커도 결과 있는 행을 고른다 (#326, #697 쿼리 모양을 바꿔도 같은 답) */
    @Test
    void 결과_있는_행을_결과_없는_모의_발송_행보다_먼저_고른다() {
        long desk = staff("데스크가");
        long pet = pet(guardian(desk, "OK"), "보리", desk);
        long schedule = groomingSchedule(pet, TODAY);
        phoneContact(schedule, "NO_ANSWER", TODAY.atTime(9, 0), desk);
        mockSms(schedule, TODAY.atTime(9, 1), desk); // 더 늦고 ID도 더 큼, 결과 없음

        TargetCandidate c = query.findOpenCandidates(TODAY, WEEK_END).stream()
                .filter(x -> x.scheduleId() == schedule).findFirst().orElseThrow();

        assertThat(c.lastToday().result()).isEqualTo("NO_ANSWER");
        assertThat(c.lastToday().method()).isEqualTo("PHONE");
    }

    @Test
    void 다른_주기의_오늘_기록은_섞이지_않는다() {
        long desk = staff("데스크가");
        long pet = pet(guardian(desk, "OK"), "보리", desk);
        long groom = groomingSchedule(pet, TODAY);
        long vaccine = vaccineSchedule(pet, "DHPPL", TODAY, null);
        phoneContact(groom, "NO_ANSWER", TODAY.atTime(9, 0), desk);
        phoneContact(vaccine, "BOOKED", TODAY.atTime(11, 0), desk); // 더 늦지만 다른 주기

        TargetCandidate c = query.findOpenCandidates(TODAY, WEEK_END).stream()
                .filter(x -> x.scheduleId() == groom).findFirst().orElseThrow();

        assertThat(c.lastToday().result()).isEqualTo("NO_ANSWER");
        assertThat(c.lastToday().contactedAt()).isEqualTo(TODAY.atTime(9, 0));
    }
}
