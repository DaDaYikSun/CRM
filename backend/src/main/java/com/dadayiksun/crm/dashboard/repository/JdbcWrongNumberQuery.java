package com.dadayiksun.crm.dashboard.repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * {@link WrongNumberQuery}의 MySQL 구현. '번호 오류'는 저장된 {@code guardian.phone_status}만 본다 (DB 설계 5-4).
 * 번호는 뒤 4자리만 읽는다 (NFR-SEC-003). 활성 아이가 없는 보호자는 수 · 목록에서 뺀다 (POL-END-002, 정책 2-9와 같게, #639).
 */
@Repository
public class JdbcWrongNumberQuery implements WrongNumberQuery {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcWrongNumberQuery(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public long count() {
        Long n = jdbc.queryForObject("""
                SELECT COUNT(*) FROM guardian g
                 WHERE g.phone_status = 'WRONG'
                   AND EXISTS (SELECT 1 FROM pet WHERE guardian_id = g.guardian_id AND status = 'ACTIVE')
                """, Map.of(), Long.class);
        return n == null ? 0 : n;
    }

    @Override
    public List<Row> page(int limit, long offset) {
        // 보호자마다 가장 최근 '번호 오류' 연락 한 줄 (같은 시각이면 나중에 남긴 행)
        List<Row> rows = jdbc.query("""
                SELECT g.guardian_id, g.name, g.phone_last4, g.phone_checked_at,
                       w.contacted_at AS wrong_at, s.name AS wrong_by
                  FROM guardian g
                  LEFT JOIN contact_log w ON w.contact_log_id = (
                        SELECT c.contact_log_id FROM contact_log c
                         WHERE c.guardian_id = g.guardian_id AND c.result = 'WRONG_NUMBER'
                         ORDER BY c.contacted_at DESC, c.contact_log_id DESC LIMIT 1)
                  LEFT JOIN staff s ON s.staff_id = w.created_by
                 WHERE g.phone_status = 'WRONG'
                   AND EXISTS (SELECT 1 FROM pet WHERE guardian_id = g.guardian_id AND status = 'ACTIVE')
                 ORDER BY w.contacted_at IS NULL, w.contacted_at DESC, g.guardian_id
                 LIMIT :limit OFFSET :offset
                """, Map.of("limit", limit, "offset", offset), (rs, i) -> {
            Date checked = rs.getDate("phone_checked_at");
            Timestamp wrongAt = rs.getTimestamp("wrong_at");
            return new Row(rs.getLong("guardian_id"), rs.getString("name"), rs.getString("phone_last4"),
                    checked == null ? null : checked.toLocalDate(), List.of(),
                    wrongAt == null ? null : wrongAt.toLocalDateTime().toLocalDate(), rs.getString("wrong_by"));
        });
        if (rows.isEmpty()) {
            return rows;
        }
        Map<Long, List<String>> pets = new HashMap<>();
        jdbc.query("""
                SELECT guardian_id, name FROM pet
                 WHERE guardian_id IN (:ids) AND status = 'ACTIVE'
                 ORDER BY pet_id
                """, Map.of("ids", rows.stream().map(Row::guardianId).toList()),
                rs -> {
                    pets.computeIfAbsent(rs.getLong("guardian_id"), k -> new ArrayList<>()).add(rs.getString("name"));
                });
        return rows.stream()
                .map(r -> new Row(r.guardianId(), r.name(), r.phoneLast4(), r.phoneCheckedAt(),
                        pets.getOrDefault(r.guardianId(), List.of()), r.wrongMarkedOn(), r.wrongMarkedBy()))
                .toList();
    }
}
