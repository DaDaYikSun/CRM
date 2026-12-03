package com.dadayiksun.crm.customer.domain;

import java.util.Set;

/**
 * 동물 종류 값 (DB 설계 4-3 {@code pet.species}, POL-REG-003, NFR-EXT-002, #414). 고양이 · 기타는 접종 예정을 만들지 않는다 (cycle).
 * 기타일 때만 동물 이름({@code species_other})을 받는다.
 */
public final class Species {

    public static final String DOG = "DOG";
    public static final String CAT = "CAT";
    public static final String OTHER = "OTHER";
    public static final Set<String> ALL = Set.of(DOG, CAT, OTHER);
    /** pet.species_other VARCHAR(20) */
    public static final int OTHER_NAME_MAX = 20;

    private Species() {
    }
}
