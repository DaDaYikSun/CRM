package com.dadayiksun.crm.customer.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 고객관리 '전체' 탭 한 줄 = 보호자 한 명 (#463). 번호는 뒤 4자리만 (NFR-SEC-003).
 * nextDueDate: 활동 중인 아이의 열린 예정 중 가장 가까운 날 (없으면 null). 판단하지 않고 저장된 예정일만 읽는다 (K17).
 */
public record GuardianListLine(long guardianId, String name, String phoneLast4, boolean noContact, List<PetName> pets,
        LocalDate nextDueDate) {

    public record PetName(long petId, String name, String status) {
    }
}
