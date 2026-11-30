package com.dadayiksun.crm.customer.dto;

import java.time.LocalDate;

/** {@code POST /api/guardians/{id}/phone-confirm} 출력 {@code { "phoneCheckedAt": "2026-11-24" }} (API 설계 3-3, C22). */
public record PhoneConfirmResponse(LocalDate phoneCheckedAt) {
}
