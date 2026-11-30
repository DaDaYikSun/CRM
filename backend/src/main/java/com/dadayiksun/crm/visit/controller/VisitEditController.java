package com.dadayiksun.crm.visit.controller;

import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.visit.service.VisitEditService;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 방문 기록 수정 (C20, FR-COM-004, API 설계 3-5). 모든 역할이 부를 수 있고(RoleAccessRules), 미용사는 본인 미용 기록만이라는
 * 검사는 {@link VisitEditService}가 한다 (POL-ACC-011, NFR-SEC-002). 출력에 다른 도메인 값이 없어 visit 안에 둔다.
 */
@RestController
public class VisitEditController {

    private final VisitEditService service;

    public VisitEditController(VisitEditService service) {
        this.service = service;
    }

    @PatchMapping("/api/visits/{id}")
    public ApiResponse<VisitEditService.Response> edit(@PathVariable("id") long id, @RequestBody JsonNode body,
                                                       CurrentStaff staff) {
        return ApiResponse.of(service.edit(id, body, staff));
    }
}
