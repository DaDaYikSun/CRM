package com.dadayiksun.crm.contact.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 연락 기록을 고칠 수 있는지 (FR-COM-004, POL-DATA-006, API 설계 3-6). 순수 함수.
 * 지난 연락 · 타임라인의 {@code editable}과 {@code PATCH /api/contacts/{id}}가 같은 판단을 쓴다 (NFR-SEC-002).
 * 연락 기록은 관리자 · 데스크만 쓰므로(T3) 역할은 API 규칙(RoleAccessRules)이 막는다.
 */
public final class ContactEditRule {

    private ContactEditRule() {
    }

    /** 본인이 남겼고, 남긴 날(한국 시간)이 오늘인가 (POL-DATA-006) */
    public static boolean ownSameDay(long createdBy, LocalDateTime contactedAt, long staffId, LocalDate today) {
        return createdBy == staffId && contactedAt.toLocalDate().equals(today);
    }

    /** 통화한 사람은 전화 기록에만 있다 (POL-CNT-003). 문자 기록에는 고칠 칸이 없다 */
    public static boolean talkedWithEditable(ContactMethod method) {
        return method == ContactMethod.PHONE;
    }

    /**
     * 다음 연락 예정일은 '전화 안 받음' 행에만 남긴다 (POL-TGT-006, ContactSaveService). 다른 결과 행에 넣으면
     * 그 항목이 목록에서 밀리므로 그 행에서만 고친다
     */
    public static boolean nextContactDateEditable(String result) {
        return ContactResult.NO_ANSWER.name().equals(result);
    }
}
