package com.dadayiksun.crm.contact.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 같은 집 일괄 적용 규칙 (FR-CNT-006, POL-CNT-004, API 설계 3-6 {@code applyToHousehold}). 순수 함수.
 *
 * <ul>
 *   <li>입력 항목에 없는 같은 집 다른 아이의 진행 중 주기에 같은 결과를 남긴다. 입력에 있는 아이의 다른 예정은 건드리지 않는다</li>
 *   <li>무지개다리 아이(POL-END-002)와 같은 집 보류 중인 아이(저장된 {@code contact_hold_until}이 오늘이거나 그 뒤,
 *       POL-TGT-003 · POL-END-003)는 연락 대상이 아니라 빠진다. 연락 대상 목록(TargetRules)과 같은 기준</li>
 *   <li>'같은 결과'는 입력 항목이 모두 같은 결과일 때만 정해진다. 항목마다 결과가 다르면 다른 아이에게 무엇을 남길지 알 수 없다
 *       (요구사항 근거 없음(설계 결정), #179)</li>
 * </ul>
 */
public final class HouseholdRule {

    /** 같은 집 아이의 진행 중 예정 하나. contactHoldUntil은 같은 집 무지개다리로 걸린 연락 보류 마감 (pet, POL-TGT-003), 없으면 null */
    public record Schedule(long scheduleId, long petId, boolean petActive, LocalDate contactHoldUntil, int noAnswerCount) {
        public Schedule(long scheduleId, long petId, boolean petActive, LocalDate contactHoldUntil) {
            this(scheduleId, petId, petActive, contactHoldUntil, 0);
        }
    }

    private HouseholdRule() {
    }

    /** 입력 항목이 모두 같은 결과면 그 결과, 비었거나 섞였으면 빈 값 */
    public static Optional<ContactResult> sharedResult(Collection<ContactResult> results) {
        if (results.isEmpty() || results.stream().anyMatch(Objects::isNull)) {
            return Optional.empty();
        }
        Set<ContactResult> distinct = Set.copyOf(results);
        return distinct.size() == 1 ? distinct.stream().findFirst() : Optional.empty();
    }

    /** 같은 결과를 더 남길 다른 아이의 예정 (결과를 따지지 않음) */
    public static List<Schedule> extraSchedules(List<Schedule> household, Set<Long> requestedPetIds,
                                                LocalDate today) {
        return extraSchedules(household, requestedPetIds, today, null);
    }

    /**
     * 같은 결과를 더 남길 다른 아이의 예정. {@code requestedPetIds}는 입력 항목에 있는 아이.
     * 결과가 '전화 안 받음'이면 이번 기록으로 2일차가 되는 주기(이미 한 번 안 받음)는 뺀다. 2일차 마침은 확인 창을 거쳐야 해서
     * 그 아이는 목록에서 따로 처리한다 (POL-CNT-004 · POL-TGT-006, 정책 담당 결정, PR #310)
     */
    public static List<Schedule> extraSchedules(List<Schedule> household, Set<Long> requestedPetIds,
                                                LocalDate today, ContactResult result) {
        return household.stream()
                .filter(s -> !requestedPetIds.contains(s.petId()))
                .filter(s -> s.petActive())
                .filter(s -> s.contactHoldUntil() == null || s.contactHoldUntil().isBefore(today))
                .filter(s -> result != ContactResult.NO_ANSWER
                        || s.noAnswerCount() + 1 < FollowUpRule.NO_ANSWER_MAX_DAYS)
                .toList();
    }
}
