package com.dadayiksun.crm.contact.domain;

import java.util.Arrays;
import java.util.Optional;

/** contact_log.method ENUM('PHONE','SMS') (DB 설계 4-11, POL-CNT-001). 지표의 방법별 전환도 이 순서로 센다. 글자는 연락 기록 요약 */
public enum ContactMethod {
    PHONE("전화"),
    SMS("문자");

    private final String label;

    ContactMethod(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static Optional<ContactMethod> parse(String raw) {
        return Arrays.stream(values()).filter(v -> v.name().equals(raw)).findFirst();
    }
}
