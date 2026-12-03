package com.dadayiksun.crm.target.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 연락 대상 목록 한 줄 = 보호자 한 명 (API 설계 3-6 {@code GET /api/targets}, POL-TGT-011).
 * {@code preferredContact} · {@code tags} · {@code contactTimeNote} · {@code nextContactDate} · {@code processedToday}는
 * 줄마다 보일 정보다 (FR-TGT-004, #173).
 *
 * @param tags            주의 태그 코드 (NO_CONTACT · SMS_ONLY · SENSITIVE · CONTACT_TIME). 없으면 빈 목록
 * @param nextContactDate 이 줄 예정 항목에 남은 다음 연락 예정일 중 가장 이른 날 (POL-TGT-005 · 006). 없으면 null
 * @param processedToday  줄의 모든 항목에 오늘 결과를 남겼으면 가장 늦은 기록. 아니면 null (POL-TGT-010)
 */
public record TargetLineResponse(
        long guardianId,
        String guardianName,
        String phoneLast4,
        String preferredContact,
        List<String> tags,
        String contactTimeNote,
        LocalDate nextContactDate,
        ProcessedToday processedToday,
        List<Pet> pets) {

    /** 아이 한 마리. {@code items}: 가장 가까운 접종 하나 + 미용, {@code moreItems}: 펼치면 보일 나머지 접종 (FR-TGT-002) */
    public record Pet(long petId, String name, List<Item> items, List<Item> moreItems) {
    }

    /**
     * 예정 항목 하나. {@code missed}는 저장된 누락 판정이 있는지 (T13), {@code missedAt}은 그 판정일 ('누락 n일째', #440)
     */
    public record Item(long scheduleId, String serviceType, String vaccineTypeName, LocalDate dueDate, boolean missed,
            LocalDate missedAt) {
    }

    /**
     * '처리됨' 줄 표시: '처리됨 · 결과 · 직원' (화면 설계 SCR-S03-02).
     *
     * @param time   기록한 시간 "HH:mm" (한국 시간)
     * @param result 결과 유형 (BOOKED · NO_ANSWER · REFUSED · OTHER_HOSPITAL · WRONG_NUMBER). 문자 모의 발송만 했으면 null
     */
    public record ProcessedToday(String staffName, String time, String result) {
    }
}
