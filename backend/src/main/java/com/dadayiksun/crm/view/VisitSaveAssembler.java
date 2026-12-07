package com.dadayiksun.crm.view;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Component;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.customer.dto.PetDetail;
import com.dadayiksun.crm.customer.service.PetDetailReader;
import com.dadayiksun.crm.cycle.domain.Schedule;
import com.dadayiksun.crm.cycle.service.CycleQueryService;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.visit.dto.RecordVisitRequest;
import com.dadayiksun.crm.visit.service.VisitService;

/**
 * 방문 저장 출력 조립 (C8, API 설계 3-5 · 4-1). visit이 저장하고 이벤트를 내면 cycle이 같은 트랜잭션에서 주기를 닫는다.
 * 그 뒤 cycle Reader(C4)로 닫힌 주기 · 다음 주기를, customer로 개인 미용 주기를 읽어 붙인다.
 * 트랜잭션은 열지 않는다 (#618, K17). 저장은 `VisitService.record()`의 트랜잭션이 맡고, 일정을 닫고 여는 cycle 리스너가 그 안에서 돌아
 * `record()`가 끝나면 바뀐 일정이 이미 저장돼 있다. 뒤의 읽기는 그 값을 읽는다. 읽기가 실패하면 방문은 저장됐는데 응답만 오류가 날 수 있고,
 * 다시 누르면 같은 날 중복 막기(V8)에 걸린다. 읽기는 단순 SELECT라 드물다.
 */
@Component
public class VisitSaveAssembler {

    private final VisitService visits;
    private final CycleQueryService cycle;
    private final PetDetailReader pets;

    public VisitSaveAssembler(VisitService visits, CycleQueryService cycle, PetDetailReader pets) {
        this.visits = visits;
        this.cycle = cycle;
        this.pets = pets;
    }

    /** 요청 번호(Idempotency-Key)로 이미 저장된 방문이면 새로 저장하지 않고 지금 기준 응답을 준다 (#625). 저장 뒤 읽기가 실패해 다시 보낸 요청도 여기서 받는다 */
    public Saved record(long petId, RecordVisitRequest req, CurrentStaff staff, String requestKey) {
        VisitService.Recorded recorded = visits.record(petId, req, staff, requestKey); // 서비스 글자는 여기서 이미 검사됐다
        long visitId = recorded.visitId();
        ServiceType service = ServiceType.valueOf(req.serviceType());
        List<Schedule> schedules = cycle.findSchedules(petId);
        Long completed = schedules.stream().filter(s -> Objects.equals(s.doneVisitId(), visitId))
                .map(Schedule::scheduleId).findFirst().orElse(null);
        NextSchedule next = schedules.stream()
                .filter(s -> s.status() == Schedule.Status.OPEN && s.serviceType() == service
                        && Objects.equals(s.vaccineTypeId(), req.vaccineTypeId()))
                .min(Comparator.comparing(Schedule::dueDate))
                .map(s -> new NextSchedule(s.scheduleId(), s.serviceType().name(), s.vaccineTypeId(), s.dueDate()))
                .orElse(null);
        PetDetail.GroomInterval groom = service == ServiceType.GROOMING
                ? pets.read(petId).pet().groomInterval() : null;
        return new Saved(new Response(visitId, completed, next, groom), recorded.replayed());
    }

    /** @param replayed true면 같은 요청 번호로 이미 저장돼 있던 방문 (API 설계 3-5: 200, 처음 저장은 201) */
    public record Saved(Response response, boolean replayed) {
    }

    public record Response(long visitId, Long completedScheduleId, NextSchedule nextSchedule,
                           PetDetail.GroomInterval groomInterval) {
    }

    public record NextSchedule(long scheduleId, String serviceType, Long vaccineTypeId, LocalDate dueDate) {
    }
}
