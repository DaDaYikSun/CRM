package com.dadayiksun.crm.visit.domain;

import java.util.Arrays;
import java.util.Optional;

/**
 * visit.service_type · schedule.service_type · reservation.service_type (DB 설계 4-9 · 4-10 · 4-16).
 * 방문 기록이 출발점이라 visit이 주인이다. cycle · contact · reservation은 이미 visit을 듣고 있으니
 * 이 enum을 가져다 써도 의존 방향(K13)이 그대로다 (#619)
 */
public enum ServiceType {
    VACCINE, GROOMING;

    /** 요청 · 조회 글자를 받는 자리에서 한 번만 바꾼다. 정해진 값이 아니면 비어 있다 */
    public static Optional<ServiceType> parse(String raw) {
        return Arrays.stream(values()).filter(v -> v.name().equals(raw)).findFirst();
    }
}
