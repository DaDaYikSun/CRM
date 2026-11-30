package com.dadayiksun.crm.contact.controller;

import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.contact.service.ContactEditService;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 연락 기록 수정 (C20, FR-COM-004, API 설계 3-6). 관리자 · 데스크만 쓴다.
 * 미용사 403은 RoleAccessRules 기본값(규칙에 없는 /api/**는 관리자 · 데스크만)이 막는다 (T3, NFR-SEC-002).
 * 연락 저장(ContactController)과 파일을 나눠 같은 집 일괄 저장(#179)과 겹치지 않게 한다.
 */
@RestController
public class ContactEditController {

    private final ContactEditService service;

    public ContactEditController(ContactEditService service) {
        this.service = service;
    }

    @PatchMapping("/api/contacts/{id}")
    public ApiResponse<ContactEditService.Response> edit(@PathVariable("id") long id, @RequestBody JsonNode body,
                                                         CurrentStaff staff) {
        return ApiResponse.of(service.edit(id, body, staff.staffId()));
    }
}
