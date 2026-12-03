package com.dadayiksun.crm.customer.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 아이 상세의 customer 몫 (API 설계 3-3 {@code GET /api/pets/{id}}). {@code schedules}는 cycle 값이라 여기 없다.
 * 조립 자리(view)가 붙인다 (R3, 4-1). 전체 번호는 없다 (NFR-SEC-003).
 * 선택 항목(등록번호 · 사진 · 펫보험)은 #169가, 번호 확인 칸(phoneStatus · phoneCheckedAt · phoneCheckNeeded)은 #170이 더했다.
 * {@code photoUrl}은 사진을 내려 주는 주소({@code GET /api/pets/{id}/photo?v=…})다. 사진이 없으면 null.
 */
public record PetDetail(PetBlock pet, GuardianBlock guardian, List<Sibling> siblings) {

    public record PetBlock(Long petId, String name, String species, String speciesOther, String status, Named breed, Named coatType,
            LocalDate birthDate, boolean birthDateEstimated, String registrationNo, String photoUrl,
            Boolean hasPetInsurance, BigDecimal weightKg, LocalDate contactHoldUntil,
            GroomInterval groomInterval) {
    }

    public record Named(Long id, String name) {
    }

    /** pet에 저장된 개인 미용 주기 캐시. 아직 없으면 null (cycle이 채운다). */
    public record GroomInterval(int days, String basis) {
    }

    /**
     * @param phoneStatus      OK · WRONG ('번호 오류' 연락 결과)
     * @param phoneCheckedAt   번호를 마지막으로 확인한 날
     * @param phoneCheckNeeded 번호 확인 배너를 띄울지. 서버가 한국 날짜로 정한다 (FR-CUS-006, POL-REG-008, #170)
     */
    public record GuardianBlock(Long guardianId, String name, String phoneLast4, List<String> tags,
            String phoneStatus, LocalDate phoneCheckedAt, boolean phoneCheckNeeded) {
    }

    public record Sibling(Long petId, String name, String status) {
    }
}
