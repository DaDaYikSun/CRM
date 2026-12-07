package com.dadayiksun.crm.cycle.domain;

import java.util.Arrays;
import java.util.Optional;

/** schedule.service_type · visit.service_type · reservation.service_type (DB 설계 4-10 · 4-9 · 4-16). 다른 도메인도 이 enum을 쓴다 (#619) */
public enum ServiceType {
    VACCINE, GROOMING;

    /** 요청 · 조회 글자를 받는 자리에서 한 번만 바꾼다. 정해진 값이 아니면 비어 있다 */
    public static Optional<ServiceType> parse(String raw) {
        return Arrays.stream(values()).filter(v -> v.name().equals(raw)).findFirst();
    }
}
