package com.dadayiksun.crm.view;

import java.util.List;
import java.util.Set;

import com.dadayiksun.crm.auth.domain.CurrentStaff;

/**
 * 계약 C9 visit 몫: 아이의 접종 · 미용 방문 줄 (FR-VIS-003, POL-DATA-008). 줄마다 기록한 직원 · 시간이 붙는다.
 * 정렬 · 쪽 나누기는 조립 자리가 한다. 실제 구현: {@link VisitTimeline} (#148).
 */
public interface VisitTimelineReader {

    /** kinds는 VACCINE · GROOMING만 온다. 보는 직원이 없어 editable은 늘 false (리포트 등) */
    List<TimelineLine> lines(long petId, Set<TimelineLine.Kind> kinds);

    /**
     * 보는 직원 기준으로 {@code editable}을 채운다 (본인 · 당일 · 역할, POL-DATA-006, #178).
     * 데려온 사람 번호는 전체 번호를 볼 수 없는 역할에게 뒤 4자리만 준다 (POL-ACC-011, NFR-SEC-003)
     */
    List<TimelineLine> lines(long petId, Set<TimelineLine.Kind> kinds, CurrentStaff viewer);
}
