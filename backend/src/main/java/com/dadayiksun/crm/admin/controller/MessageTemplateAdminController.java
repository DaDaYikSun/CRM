package com.dadayiksun.crm.admin.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.auth.access.AdminOnly;
import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.contact.dto.HospitalInfo;
import com.dadayiksun.crm.contact.dto.MessageTemplateItem;
import com.dadayiksun.crm.contact.service.HospitalInfoService;
import com.dadayiksun.crm.contact.service.MessageTemplateService;

/**
 * B-04 문자 문구 · 병원 정보 (FR-ADM-008, 계약 C18, API 설계 3-10, #180). 관리자만 (POL-ACC-002, NFR-SEC-002):
 * {@code /api/admin/**} 경로 규칙(RoleAccessRules)과 {@link AdminOnly}가 막는다.
 * 화면용 Controller만 둔다. 문구 검사 · 저장 · 변경 이력은 문구 · 병원 정보 주인 contact가 한다 (R4).
 */
@RestController
@AdminOnly
@RequestMapping("/api/admin")
public class MessageTemplateAdminController {

    private final MessageTemplateService templates;
    private final HospitalInfoService hospital;

    public MessageTemplateAdminController(MessageTemplateService templates, HospitalInfoService hospital) {
        this.templates = templates;
        this.hospital = hospital;
    }

    @GetMapping("/message-templates")
    public ApiResponse<List<MessageTemplateItem>> templates() {
        return ApiResponse.of(templates.list());
    }

    /** 문구 하나를 저장한다. 출력은 저장한 줄 */
    @PutMapping("/message-templates")
    public ApiResponse<MessageTemplateItem> saveTemplate(@RequestBody MessageTemplateItem.SaveRequest body) {
        return ApiResponse.of(templates.save(body));
    }

    @PostMapping("/message-templates/{code}/reset")
    public ApiResponse<MessageTemplateItem> resetTemplate(@PathVariable String code) {
        return ApiResponse.of(templates.reset(code));
    }

    @GetMapping("/hospital")
    public ApiResponse<HospitalInfo> hospital() {
        return ApiResponse.of(hospital.get());
    }

    @PutMapping("/hospital")
    public ApiResponse<HospitalInfo> saveHospital(@RequestBody HospitalInfo body) {
        return ApiResponse.of(hospital.save(body));
    }
}
