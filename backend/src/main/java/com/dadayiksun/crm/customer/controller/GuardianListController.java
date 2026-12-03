package com.dadayiksun.crm.customer.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.common.response.PageResponse;
import com.dadayiksun.crm.common.web.PageQuery;
import com.dadayiksun.crm.customer.dto.GuardianListLine;
import com.dadayiksun.crm.customer.service.GuardianListReader;

/** 고객관리 '전체' 탭 (#463). 관리자 · 데스크만: RoleAccessRules 기본값 (미용사 403, NFR-SEC-002) */
@RestController
@RequestMapping("/api/guardians")
public class GuardianListController {

    private final GuardianListReader reader;

    public GuardianListController(GuardianListReader reader) {
        this.reader = reader;
    }

    @GetMapping
    public ApiResponse<PageResponse<GuardianListLine>> list(@RequestParam(required = false) String page) {
        return ApiResponse.of(reader.list(PageQuery.parse(page)));
    }
}
