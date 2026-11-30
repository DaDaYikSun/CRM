package com.dadayiksun.crm.customer.controller;

import java.time.LocalDate;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.customer.service.GuardianPhoneConfirmService;

/**
 * 번호 확인함 (C22, FR-CUS-006, API 설계 3-3). 관리자 · 데스크만: 역할 검사 기본 규칙이 미용사를 403으로 막는다
 * (API 설계 2장 CUS 줄, POL-ACC-011). 미용사 화면에는 배너가 없다 (화면 설계 8-1 7번).
 */
@RestController
@RequestMapping("/api/guardians")
public class GuardianPhoneController {

    private final GuardianPhoneConfirmService confirm;

    public GuardianPhoneController(GuardianPhoneConfirmService confirm) {
        this.confirm = confirm;
    }

    @PostMapping("/{guardianId}/phone-confirm")
    public ApiResponse<PhoneConfirmed> confirm(@PathVariable long guardianId) {
        return ApiResponse.of(new PhoneConfirmed(confirm.confirm(guardianId)));
    }

    public record PhoneConfirmed(LocalDate phoneCheckedAt) {
    }
}
