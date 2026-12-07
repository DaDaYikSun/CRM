package com.dadayiksun.crm.contact.repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.dadayiksun.crm.contact.domain.ConversionRule;
import com.dadayiksun.crm.contact.domain.HouseholdRule;
import com.dadayiksun.crm.contact.dto.ContactPanelResponse;
import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.cycle.domain.ContactState;
import com.dadayiksun.crm.visit.domain.ServiceType;

/** {@link ContactQuery}의 MySQL 조회. 날짜는 백엔드가 한국 시간으로 정해 넘기고 {@code CURDATE()}는 쓰지 않는다 (DB 설계 1장). */
@Repository
public class JdbcContactQuery implements ContactQuery {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcContactQuery(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ContactPanelResponse.Guardian> guardian(long guardianId) {
        return jdbc.query("""
                SELECT guardian_id, name, phone, sub_phone, preferred_contact, sms_agreed, phone_status,
                       tag_no_contact, tag_sms_only, tag_sensitive, tag_contact_time, contact_time_note
                  FROM guardian WHERE guardian_id = :id
                """, Map.of("id", guardianId), (rs, i) -> new ContactPanelResponse.Guardian(
                rs.getLong("guardian_id"), rs.getString("name"), rs.getString("phone"), rs.getString("sub_phone"),
                rs.getString("preferred_contact"), tags(rs), rs.getString("contact_time_note"),
                rs.getBoolean("sms_agreed"), rs.getString("phone_status"))).stream().findFirst();
    }

    /** 주의 태그 코드 (API 설계 1-4, DB 4-2 칸과 1:1) */
    private static List<String> tags(ResultSet rs) throws SQLException {
        List<String> tags = new ArrayList<>();
        if (rs.getBoolean("tag_no_contact")) tags.add("NO_CONTACT");
        if (rs.getBoolean("tag_sms_only")) tags.add("SMS_ONLY");
        if (rs.getBoolean("tag_sensitive")) tags.add("SENSITIVE");
        if (rs.getBoolean("tag_contact_time")) tags.add("CONTACT_TIME");
        return tags;
    }

    @Override
    public List<PanelItem> panelItems(long guardianId, LocalDate weekEnd) {
        return jdbc.query("""
                SELECT s.schedule_id, s.pet_id, p.name AS pet_name, s.service_type, vt.name AS vaccine_type_name,
                       s.due_date, s.missed_at, s.no_answer_count, s.next_contact_date
                  FROM schedule s
                  JOIN pet p ON p.pet_id = s.pet_id
                  LEFT JOIN vaccine_type vt ON vt.vaccine_type_id = s.vaccine_type_id
                 WHERE p.guardian_id = :id AND p.status = 'ACTIVE' AND s.status = 'OPEN'
                   AND (s.due_date <= :weekEnd OR s.missed_at IS NOT NULL
                    OR (s.contact_state IN ('NONE', 'NO_ANSWER') AND s.next_contact_date IS NOT NULL))  -- 노쇼 뒤 다시 연락 · 그 뒤 전화 안 받음 (#436)
                 ORDER BY p.pet_id, s.due_date, COALESCE(vt.sort_order, 0), s.schedule_id
                """, Map.of("id", guardianId, "weekEnd", Date.valueOf(weekEnd)), (rs, i) -> new PanelItem(
                rs.getLong("pet_id"), rs.getString("pet_name"), new ContactPanelResponse.Item(
                rs.getLong("schedule_id"), rs.getString("service_type"), rs.getString("vaccine_type_name"),
                rs.getDate("due_date").toLocalDate(), rs.getDate("missed_at") != null, rs.getInt("no_answer_count"),
                rs.getDate("next_contact_date") == null ? null : rs.getDate("next_contact_date").toLocalDate())));
    }

    @Override
    public Optional<ContactPanelResponse.TodayContact> todayContact(long guardianId, LocalDate today) {
        return jdbc.query("""
                SELECT st.name AS staff_name, c.contacted_at
                  FROM contact_log c JOIN staff st ON st.staff_id = c.created_by
                 WHERE c.guardian_id = :id AND c.contacted_at >= :from AND c.contacted_at < :to
                 ORDER BY c.contacted_at DESC, c.contact_log_id DESC LIMIT 1
                """, dayParams(guardianId, today), (rs, i) -> new ContactPanelResponse.TodayContact(
                rs.getString("staff_name"), rs.getTimestamp("contacted_at").toLocalDateTime().format(HH_MM)))
                .stream().findFirst();
    }

    private static MapSqlParameterSource dayParams(long guardianId, LocalDate day) {
        return new MapSqlParameterSource("id", guardianId)
                .addValue("from", Timestamp.valueOf(day.atStartOfDay()))
                .addValue("to", Timestamp.valueOf(day.plusDays(1).atStartOfDay()));
    }

    @Override
    public long countHistory(long guardianId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM contact_log WHERE guardian_id = :id",
                Map.of("id", guardianId), Long.class);
        return n == null ? 0 : n;
    }

    /** 지난 연락 · 아이 타임라인이 같이 쓰는 줄. 항목 이름은 접종이면 접종 종류 이름, 미용이면 '미용' (#223) */
    private static final String HISTORY_SELECT = """
            SELECT c.contact_log_id, c.contacted_at, c.method, c.result, c.talked_with, c.memo, st.name AS staff_name,
                   c.created_by, c.is_edited, c.is_converted, c.is_mock_sms, p.name AS pet_name,
                   CASE WHEN s.service_type = 'GROOMING' THEN '미용' ELSE vt.name END AS item_name,
                   c.next_contact_date
              FROM contact_log c
              JOIN staff st ON st.staff_id = c.created_by
              JOIN pet p ON p.pet_id = c.pet_id
              JOIN schedule s ON s.schedule_id = c.schedule_id
              LEFT JOIN vaccine_type vt ON vt.vaccine_type_id = s.vaccine_type_id
            """;

    @Override
    public List<HistoryRow> history(long guardianId, int limit, long offset) {
        return jdbc.query(HISTORY_SELECT + """
                 WHERE c.guardian_id = :id
                 ORDER BY c.contacted_at DESC, c.contact_log_id DESC
                 LIMIT :limit OFFSET :offset
                """, new MapSqlParameterSource("id", guardianId).addValue("limit", limit).addValue("offset", offset),
                (rs, i) -> historyRow(rs));
    }

    @Override
    public List<HistoryRow> petHistory(long petId) {
        return jdbc.query(HISTORY_SELECT + """
                 WHERE c.pet_id = :petId
                 ORDER BY c.contacted_at DESC, c.contact_log_id DESC
                """, Map.of("petId", petId), (rs, i) -> historyRow(rs));
    }

    private static HistoryRow historyRow(ResultSet rs) throws SQLException {
        return new HistoryRow(rs.getLong("contact_log_id"),
                rs.getTimestamp("contacted_at").toLocalDateTime(), rs.getString("method"),
                rs.getString("result"), rs.getString("talked_with"), rs.getString("memo"),
                rs.getString("staff_name"), rs.getLong("created_by"), rs.getBoolean("is_edited"),
                rs.getBoolean("is_converted"), rs.getBoolean("is_mock_sms"), rs.getString("pet_name"),
                rs.getString("item_name"),
                rs.getDate("next_contact_date") == null ? null : rs.getDate("next_contact_date").toLocalDate());
    }

    @Override
    public List<GroupItem> groupItems(String contactGroupId) {
        return jdbc.query("""
                SELECT c.schedule_id, c.pet_id, p.name AS pet_name, c.guardian_id, g.phone, g.sms_agreed, c.result,
                       c.next_contact_date, s.no_answer_count, s.contact_state, s.next_contact_date AS prev_next_contact_date,
                       s.service_type, vt.name AS vaccine_type_name, COALESCE(vt.is_major, 0) AS is_major, s.due_date,
                       c.contacted_at, c.created_by
                  FROM contact_log c
                  JOIN schedule s ON s.schedule_id = c.schedule_id
                  JOIN pet p ON p.pet_id = c.pet_id
                  JOIN guardian g ON g.guardian_id = c.guardian_id
                  LEFT JOIN vaccine_type vt ON vt.vaccine_type_id = s.vaccine_type_id
                 WHERE c.contact_group_id = :groupId AND c.result IS NOT NULL
                 ORDER BY c.contact_log_id
                 FOR UPDATE OF s
                """, Map.of("groupId", contactGroupId), (rs, i) -> new GroupItem(rs.getLong("schedule_id"),
                rs.getLong("pet_id"), rs.getString("pet_name"), rs.getLong("guardian_id"), rs.getString("phone"),
                rs.getBoolean("sms_agreed"), rs.getString("result"),
                rs.getDate("next_contact_date") == null ? null : rs.getDate("next_contact_date").toLocalDate(),
                rs.getInt("no_answer_count"), ContactState.valueOf(rs.getString("contact_state")),
                rs.getDate("prev_next_contact_date") == null ? null : rs.getDate("prev_next_contact_date").toLocalDate(),
                ServiceType.valueOf(rs.getString("service_type")), rs.getString("vaccine_type_name"), rs.getBoolean("is_major"),
                rs.getDate("due_date").toLocalDate(), rs.getTimestamp("contacted_at").toLocalDateTime(),
                rs.getLong("created_by")));
    }

    @Override
    public Optional<CompletedSchedule> completedBy(long visitId) {
        return jdbc.query("""
                SELECT s.schedule_id, s.due_date, s.miss_threshold_days, v.visit_date
                  FROM schedule s JOIN visit v ON v.visit_id = s.done_visit_id
                 WHERE s.done_visit_id = :visitId
                """, Map.of("visitId", visitId), (rs, i) -> new CompletedSchedule(rs.getLong("schedule_id"),
                rs.getDate("due_date").toLocalDate(), rs.getInt("miss_threshold_days"),
                rs.getDate("visit_date").toLocalDate())).stream().findFirst();
    }

    @Override
    public List<ConversionRule.Contact> contactsOf(long scheduleId) {
        return jdbc.query("SELECT contact_log_id, contacted_at FROM contact_log WHERE schedule_id = :id",
                Map.of("id", scheduleId), (rs, i) -> new ConversionRule.Contact(rs.getLong("contact_log_id"),
                        rs.getTimestamp("contacted_at").toLocalDateTime()));
    }

    @Override
    public String messageTemplate(String templateCode) {
        return jdbc.queryForObject("SELECT body FROM message_template WHERE template_code = :code",
                Map.of("code", templateCode), String.class);
    }

    @Override
    public List<Long> openScheduleIdsOf(long petId, ServiceType serviceType, Collection<Long> vaccineTypeIds) {
        return openScheduleIds(petId, serviceType, vaccineTypeIds, "");
    }

    @Override
    public List<Long> bookedOpenScheduleIdsOf(long petId, ServiceType serviceType, Collection<Long> vaccineTypeIds) {
        return openScheduleIds(petId, serviceType, vaccineTypeIds, " AND contact_state = 'BOOKED'");
    }

    private List<Long> openScheduleIds(long petId, ServiceType serviceType, Collection<Long> vaccineTypeIds,
            String stateFilter) {
        if (serviceType == ServiceType.VACCINE && vaccineTypeIds.isEmpty()) {
            return List.of();
        }
        String typeFilter = serviceType == ServiceType.VACCINE ? " AND vaccine_type_id IN (:types)" : "";
        return jdbc.queryForList("SELECT schedule_id FROM schedule WHERE pet_id = :petId AND service_type = :service"
                        + " AND status = 'OPEN'" + typeFilter + stateFilter + " ORDER BY schedule_id",
                Map.of("petId", petId, "service", serviceType.name(), "types", vaccineTypeIds.isEmpty() ? List.of(-1L) : vaccineTypeIds),
                Long.class);
    }

    @Override
    public List<Long> lockOpenScheduleIds(Collection<Long> scheduleIds) {
        if (scheduleIds.isEmpty()) {
            return List.of();
        }
        return jdbc.queryForList("SELECT schedule_id FROM schedule WHERE schedule_id IN (:ids) AND status = 'OPEN'"
                + " ORDER BY schedule_id FOR UPDATE", Map.of("ids", scheduleIds), Long.class);
    }

    @Override
    public void lockPets(Collection<Long> petIds) {
        if (petIds.isEmpty()) {
            return;
        }
        jdbc.queryForList("SELECT pet_id FROM pet WHERE pet_id IN (:ids) ORDER BY pet_id FOR UPDATE",
                Map.of("ids", petIds), Long.class);
    }

    /** 같은 집 일괄 적용 범위: 이 보호자 아이들의 진행 중 주기 중 이번 주 일요일까지 또는 누락 (API 설계 3-6) */
    private static final String HOUSEHOLD_SCOPE = """
              FROM schedule s JOIN pet p ON p.pet_id = s.pet_id
             WHERE p.guardian_id = :id AND s.status = 'OPEN'
               AND (s.due_date <= :weekEnd OR s.missed_at IS NOT NULL)
            """;

    @Override
    public List<Long> householdPetIds(long guardianId, LocalDate weekEnd) {
        return jdbc.queryForList("SELECT DISTINCT s.pet_id" + HOUSEHOLD_SCOPE + " ORDER BY s.pet_id",
                Map.of("id", guardianId, "weekEnd", Date.valueOf(weekEnd)), Long.class);
    }

    @Override
    public List<OpenSchedule> openSchedules(Collection<Long> scheduleIds) {
        if (scheduleIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT s.schedule_id, s.pet_id, p.guardian_id, p.status AS pet_status, s.service_type, s.vaccine_type_id
                  FROM schedule s JOIN pet p ON p.pet_id = s.pet_id
                 WHERE s.schedule_id IN (:ids) AND s.status = 'OPEN'
                """, Map.of("ids", scheduleIds), (rs, i) -> new OpenSchedule(rs.getLong("schedule_id"),
                rs.getLong("pet_id"), rs.getLong("guardian_id"), PetStatus.valueOf(rs.getString("pet_status")) == PetStatus.ACTIVE,
                ServiceType.valueOf(rs.getString("service_type")), rs.getObject("vaccine_type_id", Long.class)));
    }

    @Override
    public List<HouseholdRule.Schedule> householdSchedules(long guardianId, LocalDate weekEnd, Collection<Long> petIds) {
        if (petIds.isEmpty()) {
            return List.of();
        }
        Map<String, Object> args = Map.of("id", guardianId, "weekEnd", Date.valueOf(weekEnd), "pets", petIds);
        // 잠금은 lockOpenScheduleIds와 같은 schedule_id 순서로 먼저 건다: 요청한 주기를 먼저 잠근 저장과 반대 순서로
        // 잠가 교착하지 않게 (PR #481 CodeRabbit 리뷰). 아래 읽기는 같은 트랜잭션이 이미 잠근 행을 정렬해 읽을 뿐이다.
        // 먼저 잠근 아이(petIds)의 주기만: 그 사이 범위에 들어온 다른 아이 주기를 아이보다 먼저 잠그지 않게 (#657)
        jdbc.queryForList("SELECT s.schedule_id" + HOUSEHOLD_SCOPE
                + " AND s.pet_id IN (:pets) ORDER BY s.schedule_id FOR UPDATE OF s", args, Long.class);
        // 같은 집 일괄 적용은 API 설계 3-6 범위만: 이번 주 일요일까지 또는 누락. 노쇼 뒤 다시 올라온 먼 예정은
        // 그 아이를 직접 고를 때만 남긴다 (PR #466 CodeRabbit 리뷰, API 설계 7장 19번)
        return jdbc.query("SELECT s.schedule_id, s.pet_id, p.status AS pet_status, p.contact_hold_until, s.no_answer_count"
                + HOUSEHOLD_SCOPE + " AND s.pet_id IN (:pets) ORDER BY p.pet_id, s.due_date, s.schedule_id",
                args, (rs, i) -> new HouseholdRule.Schedule(rs.getLong("schedule_id"),
                rs.getLong("pet_id"), PetStatus.valueOf(rs.getString("pet_status")) == PetStatus.ACTIVE,
                rs.getDate("contact_hold_until") == null ? null : rs.getDate("contact_hold_until").toLocalDate(),
                rs.getInt("no_answer_count")));
    }

    @Override
    public List<SmsTarget> smsTargets(Collection<Long> scheduleIds) {
        if (scheduleIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT s.schedule_id, s.pet_id, p.name AS pet_name, p.guardian_id, g.phone, g.sms_agreed,
                       p.status AS pet_status, s.service_type, vt.name AS vaccine_type_name,
                       COALESCE(vt.is_major, 0) AS is_major, s.due_date
                  FROM schedule s
                  JOIN pet p ON p.pet_id = s.pet_id
                  JOIN guardian g ON g.guardian_id = p.guardian_id
                  LEFT JOIN vaccine_type vt ON vt.vaccine_type_id = s.vaccine_type_id
                 WHERE s.schedule_id IN (:ids) AND s.status = 'OPEN'
                """, Map.of("ids", scheduleIds), (rs, i) -> new SmsTarget(rs.getLong("schedule_id"),
                rs.getLong("pet_id"), rs.getString("pet_name"), rs.getLong("guardian_id"), rs.getString("phone"),
                rs.getBoolean("sms_agreed"), PetStatus.valueOf(rs.getString("pet_status")) == PetStatus.ACTIVE,
                ServiceType.valueOf(rs.getString("service_type")), rs.getString("vaccine_type_name"), rs.getBoolean("is_major"),
                rs.getDate("due_date").toLocalDate()));
    }
}
