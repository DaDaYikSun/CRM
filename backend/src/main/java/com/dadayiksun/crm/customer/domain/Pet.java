package com.dadayiksun.crm.customer.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import com.dadayiksun.crm.common.audit.AuditEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.DynamicUpdate;

/**
 * 반려동물 (DB 설계 4-3). 묶음 대표 (DB 설계 머리말 애그리거트, K16 ④). 보호자와는 ID로만 잇는다.
 *
 * <p>#145는 등록에 쓰는 칸만 옮겼다. {@code species}는 등록 때 강아지 · 고양이 · 기타 중에서 받는다 (#414, 고양이 · 기타는 접종 예정 없음)
 * (POL-REG-003, NFR-EXT-002). #151이 체중 · 상태 · 연락 보류 칸을, #169가 선택 항목(등록번호 · 사진 · 펫보험,
 * FR-CUS-004) 칸을 더했다. 미용 주기 칸은 #144가 JDBC로 다룬다.
 */
@Entity
@Table(name = "pet")
// 바뀐 칸만 UPDATE한다: ① 프로필 PATCH가 동시에 올린 사진 경로(photo_url)를 옛 값으로 덮지 않게 (PR #283 리뷰)
// ② cycle이 JDBC로 쓰는 미용 주기 칸을 덮지 않게. 그 칸은 매핑하지 않는다 (K17, PetColumnOwnerGuardTest, #646)
@DynamicUpdate
public class Pet extends AuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "pet_id")
    private Long petId;

    @Column(name = "guardian_id", nullable = false)
    private Long guardianId;

    @Column(name = "name", nullable = false, length = 30)
    private String name;

    @Column(name = "name_chosung", nullable = false, length = 30)
    private String nameChosung;

    /** 동물 종류 DOG · CAT · OTHER (POL-REG-003, #414). 등록 때 정하고 프로필 수정으로는 바꾸지 않는다 */
    // DB가 ENUM이라 status처럼 enum으로 매핑한다 (Hibernate 스키마 검사, PR #447 CI)
    @Enumerated(EnumType.STRING)
    @Column(name = "species", nullable = false, length = 5)
    private PetSpecies species = PetSpecies.DOG;
    /** 기타일 때만 동물 이름 (토끼 등, 20자, #414) */
    @Column(name = "species_other", length = 20)
    private String speciesOther;
    @Column(name = "breed_id", nullable = false)
    private Long breedId;

    @Column(name = "coat_type_id", nullable = false)
    private Long coatTypeId;

    /** 추정이면 한국 날짜 오늘에서 대략 나이만큼 뺀 날 (POL-REG-004). */
    @Column(name = "birth_date", nullable = false)
    private LocalDate birthDate;

    /** true면 화면에 '추정' 표시 (POL-REG-004). */
    @Column(name = "birth_date_estimated", nullable = false)
    private boolean birthDateEstimated;

    @Column(name = "registration_no", length = 20)
    private String registrationNo;

    /** 사진 저장 폴더 안의 파일 이름만 둔다. 파일은 볼륨에 있다 (K11). 보호자가 거절하면 올리지 않아 NULL (POL-REG-007). */
    @Column(name = "photo_url", length = 255)
    private String photoUrl;

    /** NULL = 모름 (DB 설계 4-3). */
    @Column(name = "has_pet_insurance")
    private Boolean hasPetInsurance;

    @Column(name = "weight_kg", precision = 4, scale = 1)
    private BigDecimal weightKg;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 7)
    private PetStatus status = PetStatus.ACTIVE;

    @Column(name = "rainbow_at")
    private LocalDateTime rainbowAt;

    /** 이 날까지 연락 보류 (POL-TGT-003). */
    @Column(name = "contact_hold_until")
    private LocalDate contactHoldUntil;

    /** 보류 원인이 된 아이 (되돌리기용, POL-END-004). */
    @Column(name = "contact_hold_by_pet_id")
    private Long contactHoldByPetId;

    protected Pet() {
    }

    public static Pet register(Long guardianId, String name, String species, String speciesOther, Long breedId,
            Long coatTypeId, BirthDate birth) {
        Pet p = new Pet();
        p.species = PetSpecies.valueOf(species);
        p.speciesOther = speciesOther;
        p.guardianId = guardianId;
        p.name = name;
        p.nameChosung = Chosung.of(name);
        p.breedId = breedId;
        p.coatTypeId = coatTypeId;
        p.birthDate = birth.date();
        p.birthDateEstimated = birth.estimated();
        return p;
    }

    public void rename(String name) {
        this.name = name;
        this.nameChosung = Chosung.of(name);
    }

    public void changeBreed(Long breedId) {
        this.breedId = breedId;
    }

    public void changeCoatType(Long coatTypeId) {
        this.coatTypeId = coatTypeId;
    }

    /** 실제 날짜로 고치면 '추정' 표시를 뗀다 (POL-REG-004). */
    public void correctBirthDate(LocalDate birthDate) {
        this.birthDate = birthDate;
        this.birthDateEstimated = false;
    }

    public void changeWeight(BigDecimal weightKg) {
        this.weightKg = weightKg;
    }

    public void changeRegistrationNo(String registrationNo) {
        this.registrationNo = registrationNo;
    }

    public void changePetInsurance(Boolean hasPetInsurance) {
        this.hasPetInsurance = hasPetInsurance;
    }

    public void changePhoto(String photoUrl) {
        this.photoUrl = photoUrl;
    }

    public String getRegistrationNo() {
        return registrationNo;
    }

    public String getPhotoUrl() {
        return photoUrl;
    }

    public Boolean getHasPetInsurance() {
        return hasPetInsurance;
    }

    public boolean isRainbow() {
        return status == PetStatus.RAINBOW;
    }

    /** 무지개다리로 표시: 상태와 시각만 바꾼다. 같은 집 보류는 서비스가 정한다 (POL-END-001). */
    public void markRainbow(LocalDateTime at) {
        this.status = PetStatus.RAINBOW;
        this.rainbowAt = at;
    }

    /** 무지개다리 되돌리기: 상태만 되돌린다. 보류 칸은 되돌리기 서비스가 정한다 (POL-END-004). */
    public void revertRainbow() {
        this.status = PetStatus.ACTIVE;
        this.rainbowAt = null;
    }

    public void holdContact(LocalDate until, Long byPetId) {
        this.contactHoldUntil = until;
        this.contactHoldByPetId = byPetId;
    }

    public PetStatus getStatus() {
        return status;
    }

    public BigDecimal getWeightKg() {
        return weightKg;
    }

    public LocalDate getContactHoldUntil() {
        return contactHoldUntil;
    }

    public Long getContactHoldByPetId() {
        return contactHoldByPetId;
    }

    public Long getPetId() {
        return petId;
    }

    public Long getGuardianId() {
        return guardianId;
    }

    public String getName() {
        return name;
    }

    public String getNameChosung() {
        return nameChosung;
    }

    public String getSpecies() {
        return species.name();
    }

    public String getSpeciesOther() {
        return speciesOther;
    }

    public Long getBreedId() {
        return breedId;
    }

    public Long getCoatTypeId() {
        return coatTypeId;
    }

    public LocalDate getBirthDate() {
        return birthDate;
    }

    public boolean isBirthDateEstimated() {
        return birthDateEstimated;
    }
}
