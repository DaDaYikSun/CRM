package com.dadayiksun.crm.view;

import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.auth.domain.PhonePolicy;
import com.dadayiksun.crm.visit.dto.VisitLine;
import com.dadayiksun.crm.visit.service.VisitService;

/**
 * 계약 C9 visit 몫의 실제 구현 (#148): visit이 주는 방문 줄을 타임라인 줄 모양으로 옮기기만 한다 (K17).
 * editable은 visit이 보는 직원 기준으로 채운다 (#178). 보는 직원이 없으면 false
 */
@Component
public class VisitTimeline implements VisitTimelineReader {

    private final VisitService visits;

    public VisitTimeline(VisitService visits) {
        this.visits = visits;
    }

    @Override
    public List<TimelineLine> lines(long petId, Set<TimelineLine.Kind> kinds) {
        return lines(petId, kinds, null);
    }

    @Override
    public List<TimelineLine> lines(long petId, Set<TimelineLine.Kind> kinds, CurrentStaff viewer) {
        return visits.lines(petId, kinds.stream().map(Enum::name).toList(), viewer).stream()
                .map(v -> toLine(v, viewer))
                .toList();
    }

    private static TimelineLine toLine(VisitLine v, CurrentStaff viewer) {
        // 보는 직원이 없으면(리포트) 번호를 싣지 않는다
        String phone = viewer == null ? null : PhonePolicy.forRole(viewer.role(), v.broughtByPhone());
        return new TimelineLine(TimelineLine.Kind.valueOf(v.serviceType()), v.id(), v.date(), v.summary(), v.memo(),
                v.staffName(), v.recordedAt(), v.edited(), v.editable(), null, null, phone, null, null, null, null);
    }
}
