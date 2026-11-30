package com.dadayiksun.crm.contact.dto;

/**
 * B-04 문자 문구 한 줄 (FR-ADM-008, API 설계 3-10 '문자 문구', DB 4-12). {@code GET /api/admin/message-templates}의 항목이고,
 * {@code PUT} · {@code reset}의 출력이다.
 *
 * @param code        VACCINE(접종 안내) · GROOMING(미용 안내)
 * @param body        지금 쓰는 문구
 * @param defaultBody [기본 문구로 되돌리기]로 돌아갈 정책 4-3 문구
 */
public record MessageTemplateItem(String code, String body, String defaultBody) {

    /** {@code PUT /api/admin/message-templates} 입력 */
    public record SaveRequest(String code, String body) {
    }
}
