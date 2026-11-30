package com.dadayiksun.crm.target.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 연락 대상 후보 한 행: 진행 중(OPEN) 예정 일정 하나와 판단에 필요한 저장된 값.
 * 조회 전용 쿼리가 schedule(cycle) · pet · guardian(customer) · vaccine_type · contact_log(contact) · staff(auth)를 읽어 만든다 (K17 ②).
 * 값을 새로 계산하지 않는다. 누락은 저장된 {@code missedAt}만 본다 (T13).
 *
 * @param vaccineTypeName  접종이면 접종 종류 이름, 미용이면 null
 * @param vaccineSortOrder 접종 종류 순서 (같은 예정일일 때 가까운 접종을 고르는 순서)
 * @param guardian         보호자 줄에 보일 선호 연락 방법 · 주의 태그 (FR-TGT-004, #173)
 * @param lastToday        오늘(한국 시간) 이 예정 항목으로 남긴 연락 중 가장 늦은 것. 없으면 null (POL-TGT-010, POL-MISS-009)
 */
public record TargetCandidate(
        long scheduleId,
        long petId,
        String petName,
        long guardianId,
        String guardianName,
        String phoneLast4,
        ServiceType serviceType,
        String vaccineTypeName,
        int vaccineSortOrder,
        LocalDate dueDate,
        LocalDate missedAt,
        ContactState contactState,
        LocalDate nextContactDate,
        boolean petActive,
        LocalDate contactHoldUntil,
        boolean tagNoContact,
        GuardianDisplay guardian,
        TodayContact lastToday) {

    public enum ServiceType { VACCINE, GROOMING }

    /** schedule.contact_state (DB 설계 4-10) */
    public enum ContactState { NONE, NO_ANSWER, BOOKED, REFUSED, OTHER_HOSPITAL, WRONG_NUMBER, CLOSED }

    /**
     * 보호자 줄에 보일 값 (guardian 칸 그대로, DB 설계 4-2).
     *
     * @param preferredContact PHONE · SMS · null
     * @param tags             주의 태그 코드 (NO_CONTACT · SMS_ONLY · SENSITIVE · CONTACT_TIME, 연락 패널 응답과 같은 순서)
     */
    public record GuardianDisplay(String preferredContact, List<String> tags, String contactTimeNote) {
        public static final GuardianDisplay EMPTY = new GuardianDisplay(null, List.of(), null);
    }

    /**
     * 오늘 남긴 연락 한 건 (contact_log, '처리됨' 줄 표시).
     *
     * @param result 결과 유형. 문자 모의 발송만 했으면 null (DB 설계 4-11)
     */
    public record TodayContact(String staffName, LocalDateTime contactedAt, String method, String result) {
    }

    public boolean missed() {
        return missedAt != null;
    }

    /** 오늘 이 예정 항목으로 연락 결과를 남겼는지 (POL-TGT-010) */
    public boolean processedToday() {
        return lastToday != null;
    }
}
