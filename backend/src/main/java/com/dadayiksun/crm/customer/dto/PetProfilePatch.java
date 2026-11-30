package com.dadayiksun.crm.customer.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * {@code PATCH /api/pets/{id}} 입력 (바꿀 칸만, 빠진 칸은 그대로). 체중은 지울 수 없다 [?].
 *
 * <p>등록번호 · 펫보험(#169, FR-CUS-004)은 보호자 수정(API 설계 3-3)과 같게 칸이 없으면 그대로, 값이 {@code null}이면 비운다
 * (펫보험은 '모름'). record로는 둘을 못 가려 {@link JsonNode}로 받는다: 칸이 없으면 Java {@code null}, 값이 null이면 NullNode.
 */
public record PetProfilePatch(String name, LocalDate birthDate, Long breedId, Long coatTypeId, BigDecimal weightKg,
        JsonNode registrationNo, JsonNode hasPetInsurance) {
}
