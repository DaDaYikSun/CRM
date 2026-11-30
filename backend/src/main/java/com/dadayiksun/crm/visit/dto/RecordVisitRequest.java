package com.dadayiksun.crm.visit.dto;

import java.time.LocalDate;

/**
 * {@code POST /api/pets/{petId}/visits} 입력 (API 설계 3-5, C8).
 *
 * @param broughtByPhone 주 보호자와 다른 번호의 가족이 데려왔을 때 그 번호 (FR-VIS-004, POL-REG-006, #178).
 *                       그날 방문 기록에만 남기고 보호자 정보는 바꾸지 않는다. 없으면 null
 */
public record RecordVisitRequest(String serviceType, Long vaccineTypeId, LocalDate visitDate, String memo,
                                 String broughtByPhone) {

    /** 데려온 사람 번호 없이 (#148 때 모양) */
    public RecordVisitRequest(String serviceType, Long vaccineTypeId, LocalDate visitDate, String memo) {
        this(serviceType, vaccineTypeId, visitDate, memo, null);
    }
}
