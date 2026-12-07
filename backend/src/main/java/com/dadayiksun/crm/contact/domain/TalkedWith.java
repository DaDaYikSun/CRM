package com.dadayiksun.crm.contact.domain;

import java.util.Arrays;
import java.util.Optional;

/** contact_log.talked_with ENUM('SELF','FAMILY') (DB 설계 4-11, POL-CNT-003). 전화 기록에만 있다. 글자는 연락 패널 표시 */
public enum TalkedWith {
    SELF("본인"),
    FAMILY("가족");

    private final String label;

    TalkedWith(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static Optional<TalkedWith> parse(String raw) {
        return Arrays.stream(values()).filter(v -> v.name().equals(raw)).findFirst();
    }
}
