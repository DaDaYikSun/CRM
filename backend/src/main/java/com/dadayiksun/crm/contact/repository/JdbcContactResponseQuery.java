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
                  FROM (SELECT MAX(result NOT IN ('NO_ANSWER', 'WRONG_NUMBER')) AS got,
                               MAX(result = 'NO_ANSWER') AS no_answer
                          FROM contact_log
                         WHERE guardian_id = :id AND method = 'PHONE' AND result IS NOT NULL
                         GROUP BY contact_group_id) t
                 WHERE t.got = 1 OR t.no_answer = 1
                """, Map.of("id", guardianId), (rs, i) -> new Counts(rs.getLong("called"), rs.getLong("answered")));
    }
}
