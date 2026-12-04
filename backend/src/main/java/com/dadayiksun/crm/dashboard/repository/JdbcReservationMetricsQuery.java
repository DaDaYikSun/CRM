package com.dadayiksun.crm.dashboard.repository;

import java.time.LocalDate;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 예약 지표 SQL 집계 (K16 ①). 상태는 reservation.status ENUM 그대로 센다: 아직 예약됨 · 날짜 전 취소는 대상이 아니다 */
@Repository
public class JdbcReservationMetricsQuery implements ReservationMetricsQuery {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcReservationMetricsQuery(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Counts counts(LocalDate from, LocalDate to) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(r.status = 'VISITED'), 0)            AS visited,
                       COALESCE(SUM(r.status = 'NO_SHOW'), 0)            AS no_show,
                       COALESCE(SUM(r.status = 'CANCELED_SAME_DAY'), 0)  AS same_day
                  FROM reservation r
                  JOIN pet p ON p.pet_id = r.pet_id AND p.status = 'ACTIVE'
                 WHERE r.reserved_on BETWEEN :from AND :to
                   AND r.status IN ('VISITED', 'NO_SHOW', 'CANCELED_SAME_DAY')
                """,
                new MapSqlParameterSource("from", java.sql.Date.valueOf(from)).addValue("to", java.sql.Date.valueOf(to)),
                (rs, i) -> new Counts(rs.getLong("visited"), rs.getLong("no_show"), rs.getLong("same_day")));
    }
}
