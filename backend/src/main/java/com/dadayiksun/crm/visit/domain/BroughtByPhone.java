package com.dadayiksun.crm.visit.domain;

import com.dadayiksun.crm.customer.domain.PhoneNumber;

/**
 * 데려온 사람 번호 (FR-VIS-004, POL-REG-006). 주 보호자와 다른 번호의 가족이 데려오면 그날 방문 기록에만 남긴다.
 * 보호자 정보(guardian)는 읽지도 바꾸지도 않는다. 모양은 보호자 번호와 같게 숫자만 9~11자리 (DB 제약 {@code ck_visit_brought_by}).
 */
public final class BroughtByPhone {

    private BroughtByPhone() {
    }

    /** 하이픈 · 띄어쓰기를 지운 값. 비었으면 null (번호 없음) */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return PhoneNumber.normalize(raw.strip());
    }

    /** 수정 이력에 남길 뒤 4자리 (POL-DATA-007, NFR-SEC-003). 보호자 {@code phone_last4}와 같은 모양. 4자리 이하면 그대로 */
    public static String last4(String normalized) {
        return normalized.length() <= 4 ? normalized : normalized.substring(normalized.length() - 4);
    }

    /** normalize한 값이 저장할 수 있는 모양인지. null(번호 없음)도 된다 */
    public static boolean isValid(String normalized) {
        return normalized == null || PhoneNumber.isStorable(normalized);
    }
}
