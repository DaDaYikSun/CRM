package com.dadayiksun.crm.customer.controller;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.customer.dto.PhoneConfirmResponse;
import com.dadayiksun.crm.customer.service.PhoneConfirmService;

/**
 * 계약 C22 번호 확인함 {@code POST /api/guardians/{id}/phone-confirm} (S-07, API 설계 3-3, FR-CUS-006).
 *
 * <p>역할 403은 #143의 RoleAccessRules 기본 규칙이 건다: 관리자 · 데스크만, 미용사 403 (API 설계 2장, POL-ACC-011 d4).
 */
@RestController
@RequestMapping("/api/guardians")
public class PhoneConfirmController {

    private final PhoneConfirmService service;

    public PhoneConfirmController(PhoneConfirmService service) {
        this.service = service;
    }

    @PostMapping("/{guardianId}/phone-confirm")
    public ApiResponse<PhoneConfirmResponse> confirm(@PathVariable("guardianId") Long guardianId) {
        return ApiResponse.of(service.confirm(guardianId));
    }
}
