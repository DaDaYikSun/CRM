package com.dadayiksun.crm.customer.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.customer.domain.Pet;
import com.dadayiksun.crm.customer.domain.PetProfileChangedEvent;
import com.dadayiksun.crm.customer.dto.PetProfilePatch;
import com.dadayiksun.crm.customer.dto.PetProfileResponse;
import com.dadayiksun.crm.customer.repository.PetRepository;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * {@code PATCH /api/pets/{id}} 아이 프로필 수정 (C10, FR-CUS-008, POL-REG-004 · 009).
 *
 * <p>생년월일 · 품종 · 털 유형 값이 실제로 바뀌면 '프로필 바뀜' 이벤트만 낸다. 예정일 재계산은 cycle이 같은 트랜잭션에서 한다 (K13).
 * 이름 · 체중 · 등록번호 · 펫보험만 바뀌면 이벤트를 내지 않는다 (예정일과 무관, #169). 생년월일을 보내면 '추정' 표시를 뗀다 (같은 날짜여도).
 * 등록번호 · 펫보험은 칸이 없으면 그대로, null이면 비운다 (펫보험 NULL = 모름, FR-CUS-004). 빈 등록번호도 비운다.
 */
@Service
public class PetProfileService {

    private static final int NAME_MAX = 30;
    /** DECIMAL(4,1): 999.9까지, 소수 한 자리 (DB 설계 4-3). */
    private static final BigDecimal WEIGHT_MAX = new BigDecimal("999.9");
    /** VARCHAR(20) (DB 설계 4-3 registration_no). */
    private static final int REGISTRATION_NO_MAX = 20;

    private final PetRepository pets;
    private final SelectableOptionChecker options;
    private final JdbcTemplate jdbc;
    private final KstClock clock;
    private final ApplicationEventPublisher events;

    public PetProfileService(PetRepository pets, SelectableOptionChecker options, JdbcTemplate jdbc, KstClock clock,
            ApplicationEventPublisher events) {
        this.pets = pets;
        this.options = options;
        this.jdbc = jdbc;
        this.clock = clock;
        this.events = events;
    }

    @Transactional
    public PetProfileResponse update(Long petId, PetProfilePatch patch) {
        Pet pet = pets.findById(petId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        List<ErrorResponse.FieldError> errors = new ArrayList<>();

        String name = patch.name() == null ? null : patch.name().trim();
        if (name != null && name.isEmpty()) {
            throw ApiException.required("name", "아이 이름");
        }
        if (name != null && name.length() > NAME_MAX) {
            errors.add(invalid("name"));
        }
        boolean breedChanged = patch.breedId() != null && !patch.breedId().equals(pet.getBreedId());
        if (breedChanged && !options.isSelectableBreed(patch.breedId(), pet.getSpecies())) {
            errors.add(invalid("breedId"));
        }
        boolean coatChanged = patch.coatTypeId() != null && !patch.coatTypeId().equals(pet.getCoatTypeId());
        if (coatChanged && !options.isSelectableCoatType(patch.coatTypeId())) {
            errors.add(invalid("coatTypeId"));
        }
        // 미래 생년월일은 예정일을 몇 년 뒤로 밀어 연락 대상에서 조용히 빠지게 한다 (POL-REG-004)
        if (patch.birthDate() != null && patch.birthDate().isAfter(clock.today())) {
            errors.add(invalid("birthDate"));
        } else if (patch.birthDate() != null && !patch.birthDate().equals(pet.getBirthDate())
                && patch.birthDate().isAfter(firstVisitDate(petId))) {
            // 방문보다 늦은 생년월일은 접종 예정일 계산이 500으로 끝난다. 방문 저장과 같은 400 (#637, K17: visit 조회만)
            // 같은 날짜는 '추정' 떼기라 막지 않는다 (PR #644 리뷰)
            errors.add(invalid("birthDate"));
        }
        BigDecimal w = patch.weightKg();
        if (w != null && (w.signum() <= 0 || w.compareTo(WEIGHT_MAX) > 0 || w.stripTrailingZeros().scale() > 1)) {
            errors.add(invalid("weightKg"));
        }
        JsonNode regNode = patch.registrationNo();
        String registrationNo = null;
        if (regNode != null && !regNode.isNull()) {
            if (!regNode.isTextual()) {
                errors.add(invalid("registrationNo"));
            } else {
                registrationNo = regNode.asText().isBlank() ? null : regNode.asText().trim();
                if (registrationNo != null && registrationNo.length() > REGISTRATION_NO_MAX) {
                    errors.add(invalid("registrationNo"));
                }
            }
        }
        JsonNode insNode = patch.hasPetInsurance();
        if (insNode != null && !insNode.isNull() && !insNode.isBoolean()) {
            errors.add(invalid("hasPetInsurance"));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors.get(0).message(), List.copyOf(errors));
        }

        boolean birthChanged = patch.birthDate() != null && !patch.birthDate().equals(pet.getBirthDate());
        if (name != null) {
            pet.rename(name);
        }
        if (patch.birthDate() != null) {
            pet.correctBirthDate(patch.birthDate());
        }
        if (breedChanged) {
            pet.changeBreed(patch.breedId());
        }
        if (coatChanged) {
            pet.changeCoatType(patch.coatTypeId());
        }
        if (w != null) {
            pet.changeWeight(w);
        }
        if (regNode != null) {
            pet.changeRegistrationNo(registrationNo);
        }
        if (insNode != null) {
            pet.changePetInsurance(insNode.isNull() ? null : insNode.booleanValue());
        }
        if (birthChanged || breedChanged || coatChanged) {
            // cycle은 JDBC로 생년월일 · 털 유형을 읽는다. 저장 전이면 옛 값으로 예정일을 다시 계산한다 (#235 실제 DB 확인)
            pets.flush();
            events.publishEvent(new PetProfileChangedEvent(petId));
        }
        return toResponse(pet);
    }

    private PetProfileResponse toResponse(Pet p) {
        String breed = jdbc.queryForObject("SELECT name FROM breed WHERE breed_id = ?", String.class, p.getBreedId());
        String coat = jdbc.queryForObject("SELECT name FROM coat_type WHERE coat_type_id = ?", String.class,
                p.getCoatTypeId());
        return new PetProfileResponse(new PetProfileResponse.PetBlock(p.getPetId(), p.getName(), p.getSpecies(), p.getSpeciesOther(),
                p.getStatus().name(), new PetProfileResponse.Named(p.getBreedId(), breed),
                new PetProfileResponse.Named(p.getCoatTypeId(), coat), p.getBirthDate(), p.isBirthDateEstimated(),
                p.getRegistrationNo(), PetPhotoService.urlOf(p.getPetId(), p.getPhotoUrl()), p.getHasPetInsurance(),
                p.getWeightKg(), p.getContactHoldUntil()));
    }

    /** 방문이 없으면 LocalDate.MAX (막을 것이 없다). */
    private LocalDate firstVisitDate(Long petId) {
        LocalDate first = jdbc.queryForObject("SELECT MIN(visit_date) FROM visit WHERE pet_id = ?", LocalDate.class, petId);
        return first == null ? LocalDate.MAX : first;
    }

    private static ErrorResponse.FieldError invalid(String field) {
        return new ErrorResponse.FieldError(field, ErrorCode.VALIDATION_FALLBACK_MESSAGE);
    }
}
