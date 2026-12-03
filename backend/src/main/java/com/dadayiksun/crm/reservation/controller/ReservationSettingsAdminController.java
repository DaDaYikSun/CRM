package com.dadayiksun.crm.reservation.controller;

import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.SettingsResponse;
import com.dadayiksun.crm.reservation.service.ReservationSettingsService;

/**
 * B-03 예약 설정 저장 (#439, FR-RSV-008). 관리자만: /api/admin/** 규칙 (RoleAccessRules, NFR-SEC-002).
 * 읽기는 모든 역할이 쓰는 GET /api/options/reservation-settings를 그대로 쓴다.
 */
@RestController
public class ReservationSettingsAdminController {

    private final ReservationSettingsService service;

    public ReservationSettingsAdminController(ReservationSettingsService service) {
        this.service = service;
    }

    @PutMapping("/api/admin/reservation-settings")
    public ApiResponse<SettingsResponse> save(@RequestBody SettingsResponse body) {
        return ApiResponse.of(service.save(body));
    }
}
