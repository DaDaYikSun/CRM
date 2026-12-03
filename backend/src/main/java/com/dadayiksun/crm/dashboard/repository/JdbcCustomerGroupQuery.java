package com.dadayiksun.crm.dashboard.repository;

import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** {@link CustomerGroupQuery}의 MySQL 구현. 저장된 방문 · 누락 판정만 SQL로 센다 (K16 ①, K17). */
@Repository
public class JdbcCustomerGroupQuery implements CustomerGroupQuery {

    private static final String AT_RISK_WHERE = """
              FROM schedule s
              JOIN pet p ON p.pet_id = s.pet_id AND p.status = 'ACTIVE'
              JOIN guardian g ON g.guardian_id = p.guardian_id
             WHERE s.status = 'OPEN' AND s.missed_at IS NULL AND s.due_date < :today
               AND EXISTS (SELECT 1 FROM schedule m WHERE m.pet_id = s.pet_id AND m.missed_at IS NOT NULL)
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcCustomerGroupQuery(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Groups groups(LocalDate loyalRecentFrom, LocalDate windowFrom, int loyalMinVisits) {
        long[] n = new long[3];
        jdbc.query("""
                SELECT grp, COUNT(*) AS cnt FROM (
                  SELECT CASE
                           WHEN MAX(v.visit_date) >= :recent AND COALESCE(SUM(v.visit_date >= :window), 0) >= :loyal THEN 'LOYAL'
                           WHEN COALESCE(SUM(v.visit_date >= :window), 0) >= 1 THEN 'REGULAR'
                           ELSE 'DORMANT' END AS grp
                    FROM guardian g
                    JOIN pet p ON p.guardian_id = g.guardian_id AND p.status = 'ACTIVE'
                    LEFT JOIN visit v ON v.pet_id = p.pet_id
                   GROUP BY g.guardian_id) t
                 GROUP BY grp
                """,
                new MapSqlParameterSource("recent", java.sql.Date.valueOf(loyalRecentFrom))
                        .addValue("window", java.sql.Date.valueOf(windowFrom)).addValue("loyal", loyalMinVisits),
                rs -> {
                    switch (rs.getString("grp")) {
                        case "LOYAL" -> n[0] = rs.getLong("cnt");
                        case "REGULAR" -> n[1] = rs.getLong("cnt");
                        default -> n[2] = rs.getLong("cnt");
                    }
                });
        return new Groups(n[0], n[1], n[2]);
    }

    @Override
    public long atRiskCount(LocalDate today) {
        Long n = jdbc.queryForObject("SELECT COUNT(DISTINCT p.pet_id)" + AT_RISK_WHERE,
                new MapSqlParameterSource("today", java.sql.Date.valueOf(today)), Long.class);
        return n == null ? 0 : n;
    }

    @Override
    public List<AtRisk> atRisk(LocalDate today, int limit) {
        return jdbc.query("SELECT p.pet_id, p.name AS pet_name, g.name AS guardian_name, MIN(s.due_date) AS due"
                + AT_RISK_WHERE + " GROUP BY p.pet_id, p.name, g.name ORDER BY due, p.pet_id LIMIT :limit",
                new MapSqlParameterSource("today", java.sql.Date.valueOf(today)).addValue("limit", limit),
                (rs, i) -> new AtRisk(rs.getLong("pet_id"), rs.getString("pet_name"), rs.getString("guardian_name"),
                        rs.getDate("due").toLocalDate()));
    }
}
