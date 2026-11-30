package com.dadayiksun.crm.view;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.common.response.ApiResponse;

/**
 * 기록 하나의 수정 이력 (C20, POL-DATA-007, API 설계 3-7). 모든 직원이 '수정됨'을 눌러 본다.
 * 역할별 제한은 RoleAccessRules(연락 기록)와 {@link EditHistoryReader}(접종 방문 · 연락 기록)가 함께 막는다 (POL-ACC-011, NFR-SEC-002).
 */
@RestController
public class EditHistoryController {

    private final EditHistoryReader reader;

    public EditHistoryController(EditHistoryReader reader) {
        this.reader = reader;
    }

    @GetMapping("/api/edit-history")
    public ApiResponse<List<EditHistoryReader.Item>> history(@RequestParam(required = false) String targetType,
                                                             @RequestParam(required = false) String targetId,
                                                             CurrentStaff staff) {
        return ApiResponse.of(reader.read(targetType, targetId, staff));
    }
}
