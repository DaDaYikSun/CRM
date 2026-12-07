package com.dadayiksun.crm.view;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.auth.domain.PhonePolicy;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.visit.domain.ServiceType;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 기록 하나의 수정 이력 {@code GET /api/edit-history?targetType=VISIT|CONTACT_LOG&targetId=} (C20, POL-DATA-007, API 설계 3-7).
 * {@link com.dadayiksun.crm.common.audit.RecordEditLogWriter}가 남긴 change_log RECORD_EDIT 행을 최근 순으로 읽기만 한다 (K17 ②).
 * 대상 기록(visit · contact_log)이 있는지, 방문이면 접종인지 미용인지 보려고 두 도메인 테이블을 읽으므로 조립 자리에 둔다 (API 설계 4-1).
 *
 * <p>권한 (POL-DATA-007 모든 직원, POL-ACC-011): 미용사는 미용 방문의 이력만 본다. 접종 방문 · 연락 기록 이력은 403.
 * 연락 기록은 RoleAccessRules가 먼저 막고 여기서도 막는다 (NFR-SEC-002). 미용사에게 데려온 사람 번호는 뒤 4자리만 준다 (NFR-SEC-003).
 */
@Component
public class EditHistoryReader {

    static final String BROUGHT_BY = "broughtByPhone";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public EditHistoryReader(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** 수정 한 번. before · after는 바뀐 칸만 (칸 이름은 PATCH 입력 이름과 같다) */
    public record Item(JsonNode before, JsonNode after, String staffName, OffsetDateTime changedAt) {
    }

    @Transactional(readOnly = true)
    public List<Item> read(String targetTypeRaw, String targetIdRaw, CurrentStaff staff) {
        TargetType targetType = parseType(targetTypeRaw);
        long targetId = parseId(targetIdRaw);
        if (targetType == TargetType.VISIT) {
            List<String> service = jdbc.queryForList("SELECT service_type FROM visit WHERE visit_id = ?",
                    String.class, targetId);
            if (staff.role() == Role.GROOMER && !service.isEmpty() && ServiceType.parse(service.get(0)).orElse(null) != ServiceType.GROOMING) {
                throw new ApiException(ErrorCode.FORBIDDEN); // 접종 기록 거부 (POL-ACC-011)
            }
            if (service.isEmpty()) {
                throw new ApiException(ErrorCode.NOT_FOUND);
            }
        } else {
            staff.require(Role.ADMIN, Role.DESK); // 연락 기록 거부 (T3)
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM contact_log WHERE contact_log_id = ?",
                    Integer.class, targetId);
            if (n == null || n == 0) {
                throw new ApiException(ErrorCode.NOT_FOUND);
            }
        }
        List<Item> rows = jdbc.query("""
                SELECT c.before_json, c.after_json, c.created_at, s.name AS staff_name
                  FROM change_log c
                  JOIN staff s ON s.staff_id = c.created_by
                 WHERE c.category = 'RECORD_EDIT' AND c.target_type = ? AND c.target_id = ?
                 ORDER BY c.created_at DESC, c.change_log_id DESC
                """, (rs, i) -> new Item(read(rs.getString("before_json")), read(rs.getString("after_json")),
                rs.getString("staff_name"),
                rs.getTimestamp("created_at").toLocalDateTime().atZone(KstClock.ZONE).toOffsetDateTime()),
                targetType.name(), String.valueOf(targetId));
        return rows.stream()
                .map(r -> new Item(mask(r.before(), staff.role()), mask(r.after(), staff.role()), r.staffName(),
                        r.changedAt()))
                .toList();
    }

    /** 전체 번호를 볼 수 없는 역할에게 데려온 사람 번호는 뒤 4자리만 (POL-ACC-011, NFR-SEC-003, API 설계 2장) */
    static JsonNode mask(JsonNode node, Role role) {
        if (node instanceof ObjectNode obj && obj.hasNonNull(BROUGHT_BY)) {
            ObjectNode copy = obj.deepCopy();
            copy.put(BROUGHT_BY, PhonePolicy.forRole(role, obj.get(BROUGHT_BY).asText()));
            return copy;
        }
        return node;
    }

    private JsonNode read(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return json.readTree(raw);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("change_log JSON을 읽지 못했습니다", e);
        }
    }

    /** change_log.target_type 중 수정 이력이 있는 것 (RecordEditLogWriter) */
    private enum TargetType { VISIT, CONTACT_LOG }

    private static TargetType parseType(String raw) {
        String type = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        // 없거나 정해진 값 밖이면 400 (RoleAccessRules 설명의 '수정 이력 targetType 없음'). 화면은 늘 값을 보낸다
        try {
            return TargetType.valueOf(type);
        } catch (IllegalArgumentException e) {
            throw invalid("targetType");
        }
    }

    private static long parseId(String raw) {
        try {
            long id = Long.parseLong(raw == null ? "" : raw.trim());
            if (id < 1) {
                throw invalid("targetId");
            }
            return id;
        } catch (NumberFormatException e) {
            throw invalid("targetId");
        }
    }

    private static ApiException invalid(String field) {
        String message = ErrorCode.VALIDATION_FALLBACK_MESSAGE;
        return new ApiException(ErrorCode.VALIDATION_FAILED, message, List.of(new ErrorResponse.FieldError(field, message)));
    }
}
