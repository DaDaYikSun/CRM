package com.dadayiksun.crm.customer.domain;

import java.util.Arrays;
import java.util.Optional;

/** guardian.preferred_contact ENUM('PHONE','SMS') (DB 설계 4-2, FR-CUS-005). 비면 정하지 않음 */
public enum PreferredContact {
    PHONE, SMS;

    public static Optional<PreferredContact> parse(String raw) {
        return Arrays.stream(values()).filter(v -> v.name().equals(raw)).findFirst();
    }
}
