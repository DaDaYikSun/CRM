package com.dadayiksun.crm.target.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.response.PageResponse;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.common.web.PageQuery;
import com.dadayiksun.crm.target.domain.TargetCandidate;
import com.dadayiksun.crm.target.domain.TargetFilter;
import com.dadayiksun.crm.target.domain.TargetLineAssembler;
import com.dadayiksun.crm.target.domain.TargetRules;
import com.dadayiksun.crm.target.domain.TargetTab;
import com.dadayiksun.crm.target.dto.TargetLineResponse;
import com.dadayiksun.crm.target.dto.TargetSummaryResponse;
import com.dadayiksun.crm.target.repository.TargetCandidateQuery;

/**
 * 연락 대상 목록 · 요약 (C11, FR-TGT-001~003). 읽기만 한다 (K17). '오늘' · '이번 주'는 한국 시간 (POL-TGT-001).
 * 목록과 요약은 같은 판단({@link TargetRules})을 써서 탭 아이 수와 카드 숫자가 늘 같다 (FR-DASH-001).
 */
@Service
@Transactional(readOnly = true)
public class TargetQueryService {

    private final TargetCandidateQuery query;
    private final KstClock clock;

    public TargetQueryService(TargetCandidateQuery query, KstClock clock) {
        this.query = query;
        this.clock = clock;
    }

    /** 한 페이지 = 보호자 줄 10개 (NFR-PERF-002). 마지막 페이지보다 크면 빈 목록과 total (K16 ⑥) */
    public PageResponse<TargetLineResponse> list(TargetTab tab, PageQuery page) {
        return list(tab, page, TargetFilter.NONE);
    }

    /** 서비스 · 누락 기간으로 거른 목록 (FR-TGT-005, #440). 판단은 거르기 전과 같다 */
    public PageResponse<TargetLineResponse> list(TargetTab tab, PageQuery page, TargetFilter filter) {
        Day day = Day.now(clock);
        List<TargetCandidate> rows = rowsIn(tab, candidates(day), day).stream()
                .filter(c -> filter.keeps(c, tab, day.today())).toList();
        List<TargetLineResponse> lines = TargetLineAssembler.assemble(rows);
        long total = lines.size();
        List<TargetLineResponse> items = page.isBeyond(total)
                ? List.of()
                : lines.subList((int) page.offset(), (int) Math.min(total, page.offset() + page.limit()));
        return PageResponse.of(items, page, total);
    }

    public TargetSummaryResponse summary() {
        Day day = Day.now(clock);
        List<TargetCandidate> all = candidates(day);
        List<TargetCandidate> today = rowsIn(TargetTab.TODAY, all, day);
        List<TargetCandidate> week = rowsIn(TargetTab.WEEK, all, day);
        return new TargetSummaryResponse(count(today), count(week), pets(rowsIn(TargetTab.MISSED, all, day)),
                households(today), households(week));
    }

    /** 보호자(집) 단위: 목록 줄 수, 그중 모든 항목에 오늘 결과를 남긴 줄 수 ('처리됨' 줄과 같은 기준, POL-TGT-010) */
    private static TargetSummaryResponse.Count households(List<TargetCandidate> rows) {
        var byGuardian = rows.stream().collect(java.util.stream.Collectors.groupingBy(TargetCandidate::guardianId));
        long done = byGuardian.values().stream().filter(g -> g.stream().allMatch(TargetCandidate::processedToday)).count();
        return new TargetSummaryResponse.Count(byGuardian.size(), done);
    }

    /** 요청 하나 안에서는 '오늘' · '이번 주 일요일'을 한 번만 읽어 조회와 판단에 같이 쓴다 (자정을 넘겨도 어긋나지 않게) */
    private record Day(LocalDate today, LocalDate weekEnd) {
        static Day now(KstClock clock) {
            LocalDate today = clock.today();
            return new Day(today, today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)));
        }
    }

    private List<TargetCandidate> candidates(Day day) {
        return query.findOpenCandidates(day.today(), day.weekEnd());
    }

    private static List<TargetCandidate> rowsIn(TargetTab tab, List<TargetCandidate> all, Day day) {
        return all.stream().filter(c -> TargetRules.belongs(c, tab, day.today(), day.weekEnd())).toList();
    }

    private static TargetSummaryResponse.Count count(List<TargetCandidate> rows) {
        long done = rows.stream().filter(TargetCandidate::processedToday).map(TargetCandidate::petId).distinct().count();
        return new TargetSummaryResponse.Count(pets(rows), done);
    }

    private static long pets(List<TargetCandidate> rows) {
        return rows.stream().map(TargetCandidate::petId).distinct().count();
    }
}
