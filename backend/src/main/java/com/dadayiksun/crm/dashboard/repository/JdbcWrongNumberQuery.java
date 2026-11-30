package com.dadayiksun.crm.dashboard.repository;

import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.dadayiksun.crm.dashboard.dto.WrongNumberItem;

/**
 * {@link WrongNumberQuery} JDBC 구현. {@code idx_guardian_phone_status}를 쓴다 (DB 설계 6장).
 * 정렬은 마지막 확인이 오래된 보호자 먼저, 같으면 보호자 번호 순 [제안]: API 설계 3-8에 정렬이 없어 요구사항 근거 없음(설계 결정, #170).
 */
@Repository
public class JdbcWrongNumberQuery implements WrongNumberQuery {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcWrongNumberQuery(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public long count() {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM guardian WHERE phone_status = 'WRONG'", Map.of(),
                Long.class);
        return n == null ? 0 : n;
    }

    @Override
    public List<WrongNumberItem> find(int limit, long offset) {
        return jdbc.query("""
                SELECT guardian_id, name, phone_last4, phone_checked_at
                  FROM guardian
                 WHERE phone_status = 'WRONG'
                 ORDER BY phone_checked_at, guardian_id
                 LIMIT :limit OFFSET :offset
                """, Map.of("limit", limit, "offset", offset),
                (rs, i) -> new WrongNumberItem(rs.getLong("guardian_id"), rs.getString("name"),
                        rs.getString("phone_last4"), rs.getDate("phone_checked_at").toLocalDate()));
    }
}
