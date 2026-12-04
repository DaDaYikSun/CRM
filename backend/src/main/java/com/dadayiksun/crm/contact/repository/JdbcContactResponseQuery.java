package com.dadayiksun.crm.contact.repository;

import java.util.Map;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** {@link ContactResponseQuery}의 MySQL 집계 (K16 ①). */
@Repository
public class JdbcContactResponseQuery implements ContactResponseQuery {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcContactResponseQuery(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Counts counts(long guardianId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) AS called, COALESCE(SUM(t.got), 0) AS answered
                  FROM (SELECT MAX(result <> 'NO_ANSWER') AS got,
                               MAX(result <> 'WRONG_NUMBER') AS counted
                          FROM contact_log
                         WHERE guardian_id = :id AND method = 'PHONE' AND result IS NOT NULL
                         GROUP BY contact_group_id) t
                 WHERE t.counted = 1
                """, Map.of("id", guardianId), (rs, i) -> new Counts(rs.getLong("called"), rs.getLong("answered")));
    }
}
