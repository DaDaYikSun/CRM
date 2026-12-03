package com.dadayiksun.crm.customer.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.audit.RuleChangeLogWriter;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.customer.domain.Species;
import com.dadayiksun.crm.customer.dto.OptionAdminDtos.BreedInput;
import com.dadayiksun.crm.customer.dto.OptionAdminDtos.BreedItem;
import com.dadayiksun.crm.customer.dto.OptionAdminDtos.CoatTypeInput;
import com.dadayiksun.crm.customer.dto.OptionAdminDtos.CoatTypeItem;

/**
 * B-03 품종 · 털 유형 선택지 관리 (FR-ADM-005, POL-REG-002, API 설계 3-10, #182). 주인은 customer (R4).
 *
 * <ul>
 *   <li>지우지 않고 isActive = false로 숨긴다. 이미 그 값을 쓰는 아이는 그대로 보인다 (DB 설계 7장, #182 남은 질문)</li>
 *   <li>같은 이름이 있으면 409 OPTION_DUPLICATE (정책 4-2 '같은 선택지')</li>
 *   <li>바뀐 칸은 change_log에 RULE_CHANGE로 남긴다 (FR-ADM-006, C17). 바꾼 직원은 행의 updated_by에도</li>
 *   <li>선택지 테이블은 묶음 대표가 아니라 Repository 없이 쿼리로 읽고 쓴다 (K16 ④, {@link OptionQueryService}와 같음)</li>
 * </ul>
 */
@Service
@Transactional
public class OptionAdminService {

    /** DB 설계 4-4 breed.name · 4-3 coat_type.name 길이 */
    static final int BREED_NAME_MAX = 50;
    static final int COAT_NAME_MAX = 20;
    /** coat_type.default_groom_weeks는 TINYINT (DB 4-3) */
    static final int MAX_WEEKS = 127;

    private final JdbcTemplate jdbc;
    private final RuleChangeLogWriter changeLog;

    public OptionAdminService(JdbcTemplate jdbc, RuleChangeLogWriter changeLog) {
        this.jdbc = jdbc;
        this.changeLog = changeLog;
    }

    // ---- 품종

    @Transactional(readOnly = true)
    public List<BreedItem> breeds() {
        return jdbc.query("SELECT breed_id, name, default_coat_type_id, sort_order, is_active, species FROM breed"
                + " ORDER BY sort_order, breed_id", (rs, i) -> new BreedItem(rs.getLong("breed_id"), rs.getString("name"),
                rs.getObject("default_coat_type_id", Long.class), rs.getInt("sort_order"), rs.getBoolean("is_active"), rs.getString("species")));
    }

    public BreedItem createBreed(BreedInput in) {
        String name = name(in.name(), BREED_NAME_MAX);
        String species = in.species() == null || in.species().isBlank() ? Species.DOG : in.species();
        if (!Species.ALL.contains(species)) {
            throw fieldError("species", ErrorCode.VALIDATION_FALLBACK_MESSAGE);
        }
        Long coat = Boolean.TRUE.equals(in.clearDefaultCoatType()) ? null : coatTypeIdOrNull(in.defaultCoatTypeId());
        requireUniqueBreed(species, name, null);
        int sort = in.sortOrder() != null ? sortOrder(in.sortOrder())
                : jdbc.queryForObject("SELECT COALESCE(MAX(sort_order), 0) + 1 FROM breed", Integer.class);
        boolean active = in.isActive() == null || in.isActive();
        long staffId = changeLog.currentStaffId();
        try {
            jdbc.update("INSERT INTO breed (species, name, default_coat_type_id, sort_order, is_active, created_by, updated_by)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?)", species, name, coat, sort, active, staffId, staffId);
        } catch (DuplicateKeyException e) {
            throw new ApiException(ErrorCode.OPTION_DUPLICATE); // 같은 이름을 동시에 넣은 경우 (uk_breed_species_name)
        }
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        BreedItem created = new BreedItem(id, name, coat, sort, active, species);
        changeLog.log("BREED", String.valueOf(id), values((BreedItem) null), values(created));
        return created;
    }

    public BreedItem updateBreed(long breedId, BreedInput in) {
        boolean clearCoat = Boolean.TRUE.equals(in.clearDefaultCoatType());
        // 털 유형을 품종보다 먼저 잠근다: 털 유형 숨기기(털 유형 → 품종 순서)와 잠금 순서를 맞춰 교착을 피한다
        Long newCoat = clearCoat || in.defaultCoatTypeId() == null ? null : coatTypeIdOrNull(in.defaultCoatTypeId());
        // FOR UPDATE: 같은 행의 동시 PATCH가 서로의 저장을 덮어쓰지 않게, 읽기 · 이력 · UPDATE를 한 잠금 안에 둔다 (PR #256 리뷰)
        BreedItem before = jdbc.query("SELECT breed_id, name, default_coat_type_id, sort_order, is_active, species FROM breed"
                + " WHERE breed_id = ? FOR UPDATE", (rs, i) -> new BreedItem(rs.getLong("breed_id"), rs.getString("name"),
                rs.getObject("default_coat_type_id", Long.class), rs.getInt("sort_order"), rs.getBoolean("is_active"), rs.getString("species")), breedId)
                .stream().findFirst().orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        String name = in.name() == null ? before.name() : name(in.name(), BREED_NAME_MAX);
        Long coat = clearCoat ? null : in.defaultCoatTypeId() == null ? before.defaultCoatTypeId() : newCoat;
        int sort = in.sortOrder() == null ? before.sortOrder() : sortOrder(in.sortOrder());
        boolean active = in.isActive() == null ? before.isActive() : in.isActive();
        if (!name.equals(before.name())) {
            requireUniqueBreed(before.species(), name, breedId);
        }
        BreedItem after = new BreedItem(breedId, name, coat, sort, active, before.species());
        if (changeLog.log("BREED", String.valueOf(breedId), values(before), values(after))) {
            try {
                jdbc.update("UPDATE breed SET name = ?, default_coat_type_id = ?, sort_order = ?, is_active = ?,"
                        + " updated_by = ? WHERE breed_id = ?", name, coat, sort, active, changeLog.currentStaffId(), breedId);
            } catch (DuplicateKeyException e) {
                throw new ApiException(ErrorCode.OPTION_DUPLICATE);
            }
        }
        return after;
    }

    // ---- 털 유형

    @Transactional(readOnly = true)
    public List<CoatTypeItem> coatTypes() {
        return jdbc.query("SELECT coat_type_id, code, name, default_groom_weeks, sort_order, is_active FROM coat_type"
                + " ORDER BY sort_order, coat_type_id", (rs, i) -> new CoatTypeItem(rs.getLong("coat_type_id"),
                rs.getString("code"), rs.getString("name"), rs.getInt("default_groom_weeks"), rs.getInt("sort_order"),
                rs.getBoolean("is_active")));
    }

    /**
     * 이름 · 순서 · 숨기기만. 간격은 B-02에서 (예정일 다시 계산, #175). 털 유형은 4가지 고정이라 추가는 없다
     * (POL-REG-002 · T1, PR #256 정책 담당 결정). 숨기면 그 털 유형을 기본값으로 쓰던 품종의 기본값을 비운다:
     * 숨긴 id가 등록 화면 기본값으로 남으면 그 품종으로 아이를 등록할 수 없어서다 (POL-REG-002, PR #256 리뷰)
     */
    public CoatTypeItem updateCoatType(long coatTypeId, CoatTypeInput in) {
        // FOR UPDATE: 같은 행의 동시 PATCH가 서로의 저장을 덮어쓰지 않게 (PR #256 리뷰).
        // 이름 검사(requireUniqueCoatName)가 표 전체를 잠그므로, 교착을 피하려고 처음부터 표 전체를 같은 순서로 잠근다
        jdbc.queryForList("SELECT coat_type_id FROM coat_type ORDER BY coat_type_id FOR UPDATE", Long.class);
        CoatTypeItem before = jdbc.query("SELECT coat_type_id, code, name, default_groom_weeks, sort_order, is_active"
                + " FROM coat_type WHERE coat_type_id = ? FOR UPDATE", (rs, i) -> new CoatTypeItem(rs.getLong("coat_type_id"),
                rs.getString("code"), rs.getString("name"), rs.getInt("default_groom_weeks"), rs.getInt("sort_order"),
                rs.getBoolean("is_active")), coatTypeId)
                .stream().findFirst().orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        String name = in.name() == null ? before.name() : name(in.name(), COAT_NAME_MAX);
        int sort = in.sortOrder() == null ? before.sortOrder() : sortOrder(in.sortOrder());
        boolean active = in.isActive() == null ? before.isActive() : in.isActive();
        if (!name.equals(before.name())) {
            requireUniqueCoatName(name, coatTypeId);
        }
        CoatTypeItem after = new CoatTypeItem(coatTypeId, before.code(), name, before.defaultGroomWeeks(), sort, active);
        if (changeLog.log("COAT_TYPE", String.valueOf(coatTypeId), values(before), values(after))) {
            jdbc.update("UPDATE coat_type SET name = ?, sort_order = ?, is_active = ?, updated_by = ? WHERE coat_type_id = ?",
                    name, sort, active, changeLog.currentStaffId(), coatTypeId);
        }
        if (before.isActive() && !active) {
            clearDefaultCoatType(coatTypeId);
        }
        return after;
    }

    /** 숨긴 털 유형을 기본값으로 쓰던 품종의 기본값을 비운다. 품종마다 이력을 남긴다 (FR-ADM-006) */
    private void clearDefaultCoatType(long coatTypeId) {
        List<BreedItem> using = jdbc.query("SELECT breed_id, name, default_coat_type_id, sort_order, is_active, species FROM breed"
                + " WHERE default_coat_type_id = ? ORDER BY breed_id FOR UPDATE", (rs, i) -> new BreedItem(rs.getLong("breed_id"),
                rs.getString("name"), rs.getObject("default_coat_type_id", Long.class), rs.getInt("sort_order"),
                rs.getBoolean("is_active"), rs.getString("species")), coatTypeId);
        for (BreedItem b : using) {
            changeLog.log("BREED", String.valueOf(b.breedId()), values(b),
                    values(new BreedItem(b.breedId(), b.name(), null, b.sortOrder(), b.isActive(), b.species())));
            jdbc.update("UPDATE breed SET default_coat_type_id = NULL, updated_by = ? WHERE breed_id = ?",
                    changeLog.currentStaffId(), b.breedId());
        }
    }

    // ---- 검사

    private static String name(String raw, int max) {
        String name = raw == null ? "" : raw.strip(); // strip: 전각 공백(U+3000)도 지운다 (PR #256 리뷰)
        if (name.isEmpty()) {
            throw fieldError("name", ErrorCode.required("이름"));
        }
        if (name.length() > max) {
            throw fieldError("name", ErrorCode.VALIDATION_FALLBACK_MESSAGE);
        }
        return name;
    }

    private static int sortOrder(int value) {
        if (value < 0) {
            throw fieldError("sortOrder", ErrorCode.VALIDATION_FALLBACK_MESSAGE);
        }
        return value;
    }

    private Long coatTypeIdOrNull(Long id) {
        if (id == null) {
            return null;
        }
        // 숨긴 털 유형은 기본값으로 넣지 않는다: 등록 화면 목록에 없어 그 품종을 고르면 저장이 막힌다 (POL-REG-002, PR #256 리뷰)
        // FOR SHARE: 저장이 끝날 때까지 털 유형 숨기기(FOR UPDATE)를 기다리게 해, 검사와 저장 사이에 숨겨지지 않게 한다
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM coat_type WHERE coat_type_id = ? AND is_active = 1 FOR SHARE",
                Integer.class, id);
        if (n == null || n == 0) {
            throw fieldError("defaultCoatTypeId", ErrorCode.VALIDATION_FALLBACK_MESSAGE);
        }
        return id;
    }

    /** 같은 동물 종류 안에서 숨긴 것과도 겹치면 막는다 (UK가 숨김 여부를 가리지 않는다, uk_breed_species_name, #414) */
    private void requireUniqueBreed(String species, String name, Long exceptId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM breed WHERE species = ? AND name = ? AND breed_id <> ?",
                Integer.class, species, name, exceptId == null ? -1L : exceptId);
        if (n != null && n > 0) {
            throw new ApiException(ErrorCode.OPTION_DUPLICATE);
        }
    }

    /**
     * coat_type.name에는 유일 키가 없다(DB 4-3). 잠금 조회(FOR UPDATE)로 읽어 같은 이름 검사 · 저장을 한 줄로 세운다:
     * name에 인덱스가 없어 표 전체를 잠그므로, 동시에 같은 이름으로 바꾸는 두 요청 중 뒤의 것이 앞의 커밋을 보고 막힌다 (PR #256 리뷰).
     * 털 유형은 몇 개뿐이라 잠금 범위가 작다. shortcut: 행이 많아지면 새 마이그레이션으로 name 유일 키를 건다
     */
    private void requireUniqueCoatName(String name, Long exceptId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM coat_type WHERE name = ? AND coat_type_id <> ? FOR UPDATE",
                Integer.class, name, exceptId == null ? -1L : exceptId);
        if (n != null && n > 0) {
            throw new ApiException(ErrorCode.OPTION_DUPLICATE);
        }
    }

    private static ApiException fieldError(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, message, List.of(new ErrorResponse.FieldError(field, message)));
    }

    /** 이력에 남길 칸. null이면 새로 만든 것이라 '바꾸기 전'이 모두 비어 있다 */
    private static Map<String, Object> values(BreedItem b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("species", b == null ? null : b.species());
        m.put("name", b == null ? null : b.name());
        m.put("defaultCoatTypeId", b == null ? null : b.defaultCoatTypeId());
        m.put("sortOrder", b == null ? null : b.sortOrder());
        m.put("isActive", b == null ? null : b.isActive());
        return m;
    }

    private static Map<String, Object> values(CoatTypeItem c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", c == null ? null : c.name());
        m.put("defaultGroomWeeks", c == null ? null : c.defaultGroomWeeks());
        m.put("sortOrder", c == null ? null : c.sortOrder());
        m.put("isActive", c == null ? null : c.isActive());
        return m;
    }
}
