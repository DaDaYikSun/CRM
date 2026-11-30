package com.dadayiksun.crm.contact.dto;

/**
 * {@code POST /api/contacts/sms/preview} 출력 (FR-CNT-007, API 설계 3-6, #180). 입력은 {@link SendSmsRequest}와 같다.
 *
 * @param body     MessageRenderer(C18)가 채운 문구. [모의 발송으로 기록]을 누르면 같은 문구가 sms_body로 남는다
 * @param template VACCINE · GROOMING. 화면의 '접종 안내 / 미용 안내' 표시용
 */
public record SmsPreviewResponse(String body, String template) {
}
