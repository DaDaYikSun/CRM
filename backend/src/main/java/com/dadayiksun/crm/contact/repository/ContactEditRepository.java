package com.dadayiksun.crm.contact.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import com.dadayiksun.crm.cycle.domain.ContactState;
import com.dadayiksun.crm.cycle.domain.Schedule;

/**
 * 연락 기록 수정 (C20, FR-COM-004, #178). contact_log를 고치는 곳은 contact뿐이다 (K17 ①).
 * 연락 저장 · 후속 처리({@link ContactLogRepository} · {@link ContactQuery})와 파일을 나눠 둔다: 같은 집 일괄 저장(#179)과 겹치지 않게.
 * schedule(cycle)은 읽기만 한다. 고칠 때는 cycle 인터페이스 {@code ScheduleContactUpdater}를 쓴다 (C12).
 */
public interface ContactEditRepository {

    /**
     * 고칠 연락 한 행. 수정 트랜잭션 동안 그 주기(schedule) 행을 먼저, 다음에 연락 행을 잠근다 (방문 저장의 전환 표시와 같은 순서, #326).
     * 없으면 빈 값
     */
    Optional<EditTarget> forEdit(long contactLogId);

    /** 통화한 사람 · 메모 · 다음 연락 예정일을 고치고 is_edited = 1. 결과 · 방법은 고치지 않는다 (API 설계 3-6) */
    void updateEdited(long contactLogId, String talkedWith, String memo, LocalDate nextContactDate, long staffId);

    /**
     * 그 주기의 지금 연락 상태와, 이 연락 행이 그 주기의 마지막 결과 행인지 (다음 연락 예정일을 주기에 옮길지 판단).
     * schedule(cycle) 행은 읽기만 하고 트랜잭션 끝까지 잠근다: 같은 항목에 동시에 온 연락 저장과 엇갈리지 않게 (groupItems와 같음)
     */
    Optional<ScheduleState> scheduleState(long scheduleId, long contactLogId);

    record EditTarget(long contactLogId, long scheduleId, String method, String result, String talkedWith, String memo,
                      LocalDate nextContactDate, LocalDateTime contactedAt, long createdBy, boolean edited) {
    }

    /**
     * @param status        OPEN · DONE · VOID
     * @param contactState  schedule.contact_state
     * @param latestResult  이 연락 행 뒤에 같은 주기에 남긴 결과 행이 없다
     */
    record ScheduleState(Schedule.Status status, ContactState contactState, int noAnswerCount, boolean latestResult) {
    }
}
