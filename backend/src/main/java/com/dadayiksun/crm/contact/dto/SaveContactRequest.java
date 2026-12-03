package com.dadayiksun.crm.contact.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * {@code POST /api/contacts} 입력 (C13, API 설계 3-6). 검사는 {@code ContactSaveService}가 칸마다 한다.
 *
 * @param nextContactDate 비었고 결과가 '전화 안 받음'이면 서버가 내일로 채운다 (POL-TGT-006)
 * @param applyToHousehold 같은 집 일괄 적용 (FR-CNT-006, #179). 비었거나 false면 끈 것 (POL-CNT-004)
 */
public record SaveContactRequest(Long guardianId, String method, String talkedWith, String memo,
                                 LocalDate nextContactDate, List<Item> items, Boolean applyToHousehold,
                                 List<Reservation> reservations) {

    /** 예약 없이 ('예약함'만, POL-RSV-011) */
    public SaveContactRequest(Long guardianId, String method, String talkedWith, String memo, LocalDate nextContactDate,
                              List<Item> items, Boolean applyToHousehold) {
        this(guardianId, method, talkedWith, memo, nextContactDate, items, applyToHousehold, null);
    }

    /**
     * '예약함'에서 함께 잡는 예약 한 줄 = 아이 × 서비스 (API 설계 3-6, POL-RSV-011 · 014, #434).
     * scheduleIds는 이번 items에서 '예약함'을 고른 그 아이 · 서비스의 항목. 접종 종류는 그 주기들에서 정한다
     */
    public record Reservation(Long petId, String serviceType, List<Long> scheduleIds, LocalDate reservedOn,
                              LocalTime startTime, Long groomerStaffId, String memo) {
    }

    /** 예정 항목(아이 × 서비스)마다 결과 하나 (POL-CNT-002) */
    public record Item(Long scheduleId, String result) {
    }
}
