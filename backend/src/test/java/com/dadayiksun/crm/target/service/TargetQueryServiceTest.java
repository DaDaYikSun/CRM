package com.dadayiksun.crm.target.service;

import static com.dadayiksun.crm.target.domain.TargetFixtures.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.common.response.PageResponse;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.common.web.PageQuery;
import com.dadayiksun.crm.target.domain.TargetCandidate;
import com.dadayiksun.crm.target.domain.TargetFilter;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.target.domain.TargetCandidate.ContactState;
import com.dadayiksun.crm.target.domain.TargetTab;
import com.dadayiksun.crm.target.dto.TargetLineResponse;
import com.dadayiksun.crm.target.dto.TargetSummaryResponse;

/** 페이지(10개, K16 ⑥) · 요약 숫자 = 탭 아이 수(FR-DASH-001) · 한국 시간 월~일 경계(POL-TGT-001). */
class TargetQueryServiceTest {

    /** 한국 시간으로 정한 순간의 시계 */
    private static KstClock kst(int y, int m, int d, int hour) {
        return new KstClock(Clock.fixed(ZonedDateTime.of(y, m, d, hour, 0, 0, 0, KstClock.ZONE).toInstant(), KstClock.ZONE));
    }

    private static TargetQueryService service(KstClock clock, List<TargetCandidate> rows) {
        return new TargetQueryService((today, weekEnd) -> rows, clock);
    }

    @Test
    void 보호자_줄_10개씩_나눠_보여주고_마지막보다_큰_페이지는_빈_목록과_total() {
        List<TargetCandidate> rows = new ArrayList<>();
        for (int i = 1; i <= 11; i++) {
            rows.add(row(i).guardian(i, "보호자" + i).pet(i, "아이" + i).due(LocalDate.of(2026, 11, 25)).build());
        }
        TargetQueryService s = service(kst(2026, 11, 25, 10), rows);

        PageResponse<TargetLineResponse> p1 = s.list(TargetTab.TODAY, PageQuery.parse("1"));
        PageResponse<TargetLineResponse> p2 = s.list(TargetTab.TODAY, PageQuery.parse("2"));
        PageResponse<TargetLineResponse> p3 = s.list(TargetTab.TODAY, PageQuery.parse("3"));

        assertThat(p1.items()).hasSize(10);
        assertThat(p2.items()).hasSize(1);
        assertThat(p3.items()).isEmpty();
        assertThat(p3.total()).isEqualTo(11);
    }

    @Test
    void 요약_숫자는_각_탭의_아이_수와_같고_처리한_수는_오늘_결과를_남긴_아이_수() {
        List<TargetCandidate> rows = List.of(
                // 같은 아이 접종 2개 → 아이 수는 1
                row(1).pet(1, "보리").guardian(1, "가").due(LocalDate.of(2026, 11, 24)).build(),
                row(2).pet(1, "보리").guardian(1, "가").vaccine("광견병", 4).due(LocalDate.of(2026, 11, 25)).build(),
                // 오늘 예약함으로 처리 → 오늘 탭에 남고 처리한 수 1
                row(3).pet(2, "콩이").guardian(2, "나").state(ContactState.BOOKED).processedToday()
                        .due(LocalDate.of(2026, 11, 25)).build(),
                // 이번 주 일요일
                row(4).pet(3, "초코").guardian(3, "다").due(LocalDate.of(2026, 11, 29)).build(),
                // 누락
                row(5).pet(4, "나나").guardian(4, "라").due(LocalDate.of(2026, 11, 1)).missedAt(LocalDate.of(2026, 11, 16)).build());
        TargetQueryService s = service(kst(2026, 11, 25, 10), rows);

        TargetSummaryResponse sum = s.summary();

        assertThat(sum.today()).isEqualTo(new TargetSummaryResponse.Count(2, 1));
        assertThat(sum.week()).isEqualTo(new TargetSummaryResponse.Count(3, 1));
        assertThat(sum.missed()).isEqualTo(1);
        // 오늘 탭 집 수: 가(처리 안 함) · 나(처리함) → 2집 중 1집 (#440)
        assertThat(sum.todayHouseholds()).isEqualTo(new TargetSummaryResponse.Count(2, 1));
        // 이번 주 탭 집 수: 가 · 나(처리함) · 다 → 3집 중 1집 (#446)
        assertThat(sum.weekHouseholds()).isEqualTo(new TargetSummaryResponse.Count(3, 1));
        assertThat(petsIn(s, TargetTab.TODAY)).isEqualTo(sum.today().total());
        assertThat(petsIn(s, TargetTab.WEEK)).isEqualTo(sum.week().total());
        assertThat(petsIn(s, TargetTab.MISSED)).isEqualTo(sum.missed());
    }

    @Test
    void 이번_주는_한국_시간_월요일부터_일요일까지() {
        TargetCandidate nextMonday = row(1).due(LocalDate.of(2026, 11, 30)).build();
        // 일요일 23시(한국 시간)에는 다음 날(월요일) 예정이 이번 주 탭에 없다
        assertThat(service(kst(2026, 11, 29, 23), List.of(nextMonday)).summary().week().total()).isZero();
        // 월요일 0시(한국 시간, UTC로는 일요일 15시)에는 오늘 탭에 있다
        assertThat(service(kst(2026, 11, 30, 0), List.of(nextMonday)).summary().today().total()).isEqualTo(1);
    }

    @Test
    void 요청_중에_자정이_지나도_조회와_판단은_같은_날짜를_쓴다() {
        // 첫 번째로 시계를 읽을 때는 일요일 23:59:59, 그 뒤로는 월요일 0시
        Clock ticking = new Clock() {
            private int reads;

            @Override
            public java.time.ZoneId getZone() {
                return KstClock.ZONE;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public java.time.Instant instant() {
                ZonedDateTime t = reads++ == 0
                        ? ZonedDateTime.of(2026, 11, 29, 23, 59, 59, 0, KstClock.ZONE)
                        : ZonedDateTime.of(2026, 11, 30, 0, 0, 0, 0, KstClock.ZONE);
                return t.toInstant();
            }
        };
        TargetCandidate mondayDue = row(1).due(LocalDate.of(2026, 11, 30)).build();
        TargetQueryService s = service(new KstClock(ticking), List.of(mondayDue));

        // 요청을 시작한 날(일요일) 기준: 월요일 예정은 오늘 탭에 없다
        assertThat(s.summary().today().total()).isZero();
    }

    private static long petsIn(TargetQueryService s, TargetTab tab) {
        return s.list(tab, PageQuery.parse("1")).items().stream()
                .flatMap(line -> line.pets().stream()).map(TargetLineResponse.Pet::petId).distinct().count();
    }

    @Test
    void 처리됨_탭은_오늘_결과를_남긴_줄만_서비스와_누락_기간으로_거를_수_있다() {
        // #440, FR-TGT-005. 오늘 2026-11-25
        List<TargetCandidate> rows = List.of(
                row(1).guardian(1, "가").pet(1, "보리").processedToday().build(),
                row(2).guardian(2, "나").pet(2, "콩이").grooming().build(),
                row(3).guardian(3, "다").pet(3, "초코").due(LocalDate.of(2026, 11, 1)).missedAt(LocalDate.of(2026, 11, 16)).build(),
                row(4).guardian(4, "라").pet(4, "나나").grooming().due(LocalDate.of(2026, 4, 1))
                        .missedAt(LocalDate.of(2026, 5, 1)).build());
        TargetQueryService s = service(kst(2026, 11, 25, 10), rows);
        PageQuery p = PageQuery.parse("1");

        assertThat(guardians(s.list(TargetTab.DONE, p))).containsExactly(1L);
        assertThat(guardians(s.list(TargetTab.TODAY, p, TargetFilter.parse("grooming", null)))).containsExactly(2L);
        assertThat(guardians(s.list(TargetTab.MISSED, p, TargetFilter.parse(null, "3m")))).containsExactly(3L);
        assertThat(guardians(s.list(TargetTab.MISSED, p, TargetFilter.parse(null, "all")))).containsExactly(4L, 3L);
        // 누락 판정일을 줄에 싣는다 ('누락 n일째')
        assertThat(s.list(TargetTab.MISSED, p).items().get(1).pets().get(0).items().get(0).missedAt())
                .isEqualTo(LocalDate.of(2026, 11, 16));
        assertThatThrownBy(() -> TargetFilter.parse("bath", null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> TargetFilter.parse(null, "1y")).isInstanceOf(ApiException.class);
    }

    private static List<Long> guardians(PageResponse<TargetLineResponse> page) {
        return page.items().stream().map(TargetLineResponse::guardianId).toList();
    }
}
