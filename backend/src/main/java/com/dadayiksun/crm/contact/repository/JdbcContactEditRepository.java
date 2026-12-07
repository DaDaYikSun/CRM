package com.dadayiksun.crm.contact.repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.dadayiksun.crm.cycle.domain.ContactState;
import com.dadayiksun.crm.cycle.domain.Schedule;

/** {@link ContactEditRepository}의 MySQL 구현 (#178). */
@Repository
public class JdbcContactEditRepository implements ContactEditRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcContactEditRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<EditTarget> forEdit(long contactLogId) {
        // 주기(schedule)를 먼저 잠근다. 방문 저장의 전환 표시(주기 완료 → contact_log)와 같은 순서라 교착되지 않는다 (#326).
        // FOR UPDATE OF s라 안쪽 contact_log 읽기는 잠그지 않는다. 연락 행의 schedule_id는 바뀌지 않는다
        jdbc.query("""
                SELECT s.schedule_id FROM schedule s
                 WHERE s.schedule_id = (SELECT c.schedule_id FROM contact_log c WHERE c.contact_log_id = :id)
                 FOR UPDATE OF s
                """, Map.of("id", contactLogId), rs -> null);
        return jdbc.query("""
                SELECT contact_log_id, schedule_id, method, result, talked_with, memo, next_contact_date,
                       contacted_at, created_by, is_edited
                  FROM contact_log WHERE contact_log_id = :id FOR UPDATE
                """, Map.of("id", contactLogId), (rs, i) -> new EditTarget(rs.getLong("contact_log_id"),
                rs.getLong("schedule_id"), rs.getString("method"), rs.getString("result"),
                rs.getString("talked_with"), rs.getString("memo"),
                rs.getDate("next_contact_date") == null ? null : rs.getDate("next_contact_date").toLocalDate(),
                rs.getTimestamp("contacted_at").toLocalDateTime(), rs.getLong("created_by"),
                rs.getBoolean("is_edited"))).stream().findFirst();
    }

    @Override
    public void updateEdited(long contactLogId, String talkedWith, String memo, LocalDate nextContactDate,
                             long staffId) {
        jdbc.update("""
                UPDATE contact_log
                   SET talked_with = :talkedWith, memo = :memo, next_contact_date = :next, is_edited = 1,
                       updated_by = :staff
                 WHERE contact_log_id = :id
                """, new MapSqlParameterSource("id", contactLogId).addValue("talkedWith", talkedWith)
                .addValue("memo", memo).addValue("next", nextContactDate == null ? null : Date.valueOf(nextContactDate))
                .addValue("staff", staffId));
    }

    @Override
    public Optional<ScheduleState> scheduleState(long scheduleId, long contactLogId) {
        // 마지막 결과 행: 연락 시각, 같으면 ID가 더 큰 행이 뒤 (지난 연락 정렬과 같음)
        // 하위 쿼리도 잠금 읽기(FOR SHARE): forEdit 첫 읽기 때 정해진 옛 스냅샷이 아니라, 주기 잠금을 기다리는 동안 커밋된 결과까지 본다 (C12, #326)
        return jdbc.query("""
                SELECT s.status, s.contact_state, s.no_answer_count,
                       NOT EXISTS (SELECT 1 FROM contact_log later, contact_log me
                                    WHERE me.contact_log_id = :logId AND later.schedule_id = s.schedule_id
                                      AND later.result IS NOT NULL AND later.contact_log_id <> me.contact_log_id
                                      AND (later.contacted_at > me.contacted_at
                                           OR (later.contacted_at = me.contacted_at
                                               AND later.contact_log_id > me.contact_log_id))
                                    FOR SHARE) AS latest_result
                  FROM schedule s
                 WHERE s.schedule_id = :scheduleId
                 FOR UPDATE OF s
                """, new MapSqlParameterSource("scheduleId", scheduleId).addValue("logId", contactLogId),
                (rs, i) -> new ScheduleState(Schedule.Status.valueOf(rs.getString("status")),
                        ContactState.valueOf(rs.getString("contact_state")),
                        rs.getInt("no_answer_count"), rs.getBoolean("latest_result")))
                .stream().findFirst();
    }
}
