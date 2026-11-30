package com.dadayiksun.crm.view;

import java.util.List;

import com.dadayiksun.crm.auth.domain.CurrentStaff;

/**
 * 계약 C9 contact 몫: 아이의 연락 줄 (FR-VIS-003, POL-DATA-008). 전환 여부는 저장된 {@code is_converted}만 준다 (K17).
 * 실제 구현: {@link ContactTimeline} (#153).
 */
public interface ContactTimelineReader {

    /** 보는 직원이 없어 editable은 늘 false (리포트 등) */
    List<TimelineLine> lines(long petId);

    /** 보는 직원 기준으로 {@code editable}을 채운다: 본인이 오늘 남긴 줄 (POL-DATA-006, #178) */
    List<TimelineLine> lines(long petId, CurrentStaff viewer);
}
