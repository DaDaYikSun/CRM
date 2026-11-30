package com.dadayiksun.crm.dashboard.dto;

import java.time.LocalDate;

/**
 * 번호 오류 모음 한 줄 {@code { guardianId, name, phoneLast4, phoneCheckedAt }} (API 설계 3-8, C22).
 * 목록이라 전체 번호 없이 뒤 4자리만 준다 (API 설계 1-4, NFR-SEC-003).
 */
public record WrongNumberItem(Long guardianId, String name, String phoneLast4, LocalDate phoneCheckedAt) {
}
