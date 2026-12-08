package com.dadayiksun.crm.target.repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.target.domain.TargetCandidate.ContactState;
import com.dadayiksun.crm.target.domain.TargetCandidate.GuardianDisplay;
import com.dadayiksun.crm.target.domain.TargetCandidate.ServiceType;
import com.dadayiksun.crm.target.domain.TargetCandidate.TodayContact;
import com.dadayiksun.crm.target.domain.TargetCandidate;

/**
 * {@link TargetCandidateQuery}의 MySQL 조회. 날짜는 백엔드가 한국 시간으로 정해 넘기고 {@code CURDATE()}는 쓰지 않는다
 * (DB 설계 1장). '오늘 처리'는 {@code contact_log.contacted_at}이 오늘 0시 이상 내일 0시 미만인 기록이다 (한국 시간 저장).
 * 그중 가장 늦은 한 건의 기록한 직원(staff, auth) · 시간 · 결과를 '처리됨' 줄에 보인다 (FR-TGT-004, #173).
 * 결과가 있는 행을 먼저 고른다: 2일차 모의 발송 행(result NULL)은 전화 행과 시각이 같고 ID가 커서 결과가 비었다 (#326).
 * 보호자 선호 연락 방법 · 주의 태그도 guardian 칸 그대로 읽는다. 모두 읽기만 한다 (K17 ②).
 */
@Repository
public class JdbcTargetCandidateQuery implements TargetCandidateQuery {

    private static final String SQL = """
            SELECT s.schedule_id, s.pet_id, p.name AS pet_name, p.guardian_id, g.name AS guardian_name, g.phone_last4,
                   s.service_type, vt.name AS vaccine_type_name, COALESCE(vt.sort_order, 0) AS vaccine_sort_order,
                   s.due_date, s.missed_at, s.contact_state, s.next_contact_date,
                   p.status AS pet_status, p.contact_hold_until,
                   g.preferred_contact, g.tag_no_contact, g.tag_sms_only, g.tag_sensitive, g.tag_contact_time,
                   g.contact_time_note,
                   lc.contact_log_id AS today_log_id, lc.contacted_at AS today_at, lc.method AS today_method,
                   lc.result AS today_result, st.name AS today_staff_name
              FROM schedule s
              JOIN pet p ON p.pet_id = s.pet_id
              JOIN guardian g ON g.guardian_id = p.guardian_id
              LEFT JOIN vaccine_type vt ON vt.vaccine_type_id = s.vaccine_type_id
              LEFT JOIN (SELECT c.contact_log_id, c.schedule_id, c.contacted_at, c.method, c.result, c.created_by,
                                ROW_NUMBER() OVER (PARTITION BY c.schedule_id
                                  ORDER BY c.result IS NULL, c.contacted_at DESC, c.contact_log_id DESC) AS rn
                           FROM contact_log c
                          WHERE c.contacted_at >= :todayStart AND c.contacted_at < :tomorrowStart) lc
                     ON lc.schedule_id = s.schedule_id AND lc.rn = 1  -- 오늘 기록만 먼저 모아 일정별 1건을 고른다: 일정 행마다 서브쿼리를 돌리지 않는다 (#697)
              LEFT JOIN staff st ON st.staff_id = lc.created_by
             WHERE s.status = 'OPEN'
               AND (s.due_date <= :weekEnd OR s.missed_at IS NOT NULL
                    OR (s.contact_state IN ('NONE', 'NO_ANSWER') AND s.next_contact_date IS NOT NULL)  -- 노쇼 뒤 다시 연락 · 그 뒤 전화 안 받음 (#436)
                    OR lc.contact_log_id IS NOT NULL)  -- 오늘 결과를 남긴 줄은 그날 남긴다 (POL-TGT-010, PR #461 신아림 리뷰)
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcTargetCandidateQuery(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<TargetCandidate> findOpenCandidates(LocalDate today, LocalDate weekEnd) {
        Map<String, Object> params = Map.of(
                "weekEnd", Date.valueOf(weekEnd),
                "todayStart", Timestamp.valueOf(today.atStartOfDay()),
                "tomorrowStart", Timestamp.valueOf(today.plusDays(1).atStartOfDay()));
        return jdbc.query(SQL, params, (rs, i) -> map(rs));
    }

    private static TargetCandidate map(ResultSet rs) throws SQLException {
        return new TargetCandidate(
                rs.getLong("schedule_id"),
                rs.getLong("pet_id"),
                rs.getString("pet_name"),
                rs.getLong("guardian_id"),
                rs.getString("guardian_name"),
                rs.getString("phone_last4"),
                ServiceType.valueOf(rs.getString("service_type")),
                rs.getString("vaccine_type_name"),
                rs.getInt("vaccine_sort_order"),
                date(rs, "due_date"),
                date(rs, "missed_at"),
                ContactState.valueOf(rs.getString("contact_state")),
                date(rs, "next_contact_date"),
                PetStatus.valueOf(rs.getString("pet_status")) == PetStatus.ACTIVE,
                date(rs, "contact_hold_until"),
                rs.getBoolean("tag_no_contact"),
                guardian(rs),
                todayContact(rs));
    }

    /** 주의 태그 코드 (API 설계 1-4, DB 4-2 칸과 1:1). 순서는 연락 패널 응답(JdbcContactQuery)과 같다 */
    private static GuardianDisplay guardian(ResultSet rs) throws SQLException {
        List<String> tags = new ArrayList<>();
        if (rs.getBoolean("tag_no_contact")) tags.add("NO_CONTACT");
        if (rs.getBoolean("tag_sms_only")) tags.add("SMS_ONLY");
        if (rs.getBoolean("tag_sensitive")) tags.add("SENSITIVE");
        if (rs.getBoolean("tag_contact_time")) tags.add("CONTACT_TIME");
        return new GuardianDisplay(rs.getString("preferred_contact"), List.copyOf(tags), rs.getString("contact_time_note"));
    }

    private static TodayContact todayContact(ResultSet rs) throws SQLException {
        rs.getLong("today_log_id");
        if (rs.wasNull()) {
            return null;
        }
        Timestamp at = rs.getTimestamp("today_at");
        return new TodayContact(rs.getString("today_staff_name"), at == null ? null : at.toLocalDateTime(),
                rs.getString("today_method"), rs.getString("today_result"));
    }

    private static LocalDate date(ResultSet rs, String column) throws SQLException {
        Date d = rs.getDate(column);
        return d == null ? null : d.toLocalDate();
    }
}
