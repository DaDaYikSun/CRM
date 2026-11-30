package com.dadayiksun.crm.common.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * '보낸 칸만 고침' PATCH 본문 읽기 (API 설계 3-5 · 3-6 {@code PATCH}, #178). 칸이 없음(그대로 둠)과 {@code null}(비움)을 나눈다.
 * 정해진 칸 밖을 보내거나 칸 값이 글자 · null이 아니면 {@code 400 VALIDATION_FAILED}, 문구는 공통 문구 (정책 4-2 '입력 값 오류').
 * 칸마다 어떤 값이 되는지(업무 규칙)는 부르는 도메인이 정한다. 여기는 모양만 본다 (K16 ③).
 */
public final class PatchBody {

    /** 보낸 칸 → 글자 값(null 가능). 보낸 순서를 지킨다 */
    private final Map<String, String> values;

    private PatchBody(Map<String, String> values) {
        this.values = values;
    }

    /**
     * @param body    요청 본문 (JSON 객체)
     * @param allowed 고칠 수 있는 칸 이름
     */
    public static PatchBody parse(JsonNode body, Set<String> allowed) {
        if (body == null || !body.isObject()) {
            throw invalid(List.of());
        }
        Map<String, String> values = new LinkedHashMap<>();
        List<ErrorResponse.FieldError> errors = new ArrayList<>();
        for (Map.Entry<String, JsonNode> field : body.properties()) {
            JsonNode value = field.getValue();
            if (!allowed.contains(field.getKey()) || !(value.isNull() || value.isTextual())) {
                errors.add(new ErrorResponse.FieldError(field.getKey(), ErrorCode.VALIDATION_FALLBACK_MESSAGE));
            } else {
                values.put(field.getKey(), value.isNull() ? null : value.asText());
            }
        }
        if (!errors.isEmpty()) {
            throw invalid(errors);
        }
        return new PatchBody(values);
    }

    public boolean has(String field) {
        return values.containsKey(field);
    }

    /** 보낸 값. 보내지 않았거나 null이면 null ({@link #has}로 나눈다) */
    public String get(String field) {
        return values.get(field);
    }

    private static ApiException invalid(List<ErrorResponse.FieldError> errors) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, ErrorCode.VALIDATION_FALLBACK_MESSAGE, List.copyOf(errors));
    }
}
