package com.dadayiksun.crm.reservation.repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.reservation.domain.ReservationRules.Booked;
import com.dadayiksun.crm.reservation.domain.ReservationStatus;

/** {@link ReservationRepository}의 MySQL 구현. 날짜 · 시각은 서비스가 한국 시간으로 정해 넘긴다 (DB 설계 1장). */
@Repository
public class JdbcReservationRepository implements ReservationRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcReservationRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<PetInfo> pet(long petId) {
        return jdbc.query("""
                SELECT p.guardian_id, p.status, c.code AS coat_code
                  FROM pet p JOIN coat_type c ON c.coat_type_id = p.coat_type_id
                 WHERE p.pet_id = :id
                 FOR UPDATE OF p
                """, Map.of("id", petId),
                (rs, i) -> new PetInfo(rs.getLong("guardian_id"), PetStatus.valueOf(rs.getString("status")), rs.getString("coat_code")))
                .stream().findFirst();
    }

    @Override
    public boolean isActiveGroomer(long staffId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM staff WHERE staff_id = :id AND role = 'GROOMER' AND is_active = 1",
                Map.of("id", staffId), Integer.class);
        return n != null && n > 0;
    }

    @Override
    public boolean allSelectableVaccineTypes(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return false;
        }
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM vaccine_type WHERE vaccine_type_id IN (:ids) AND is_active = 1",
                Map.of("ids", ids), Integer.class);
        return n != null && n == new HashSet<>(ids).size();
    }

    @Override
    public void lockReservationWrites() {
        // 예약 쓰기를 늘 있는 행 하나(예약 설정 '여는 시각')로 먼저 줄 세운다. 그날 '예약됨' 행이 없으면 날짜 행 FOR UPDATE는
        // 간격 잠금만 걸고, 간격 잠금끼리는 함께 잡혀 동시 저장 두 건이 INSERT에서 교착했다 (PR #455 · #457 CodeRabbit 리뷰).
        // 만들기 · 고치기가 다른 어떤 행보다 이 행을 먼저 잡아야 서로 다른 순서로 잠가 교착하지 않는다 (PR #459 · #462 리뷰).
        // 병원 하나의 예약 저장은 드물어 기다림은 짧다. 남은 잠금 시간 초과는 서비스가 RESERVATION_CONFLICT로 바꾼다
        jdbc.query("SELECT setting_key FROM setting WHERE setting_key = 'RESERVATION_OPEN_TIME' FOR UPDATE",
                Map.of(), (rs, i) -> rs.getString(1));
    }

    @Override
    public List<Booked> lockBookedOn(LocalDate date) {
        return jdbc.query("""
                SELECT reservation_id, service_type, start_time, end_time, groomer_staff_id, pet_id
                  FROM reservation
                 WHERE reserved_on = :date AND status = 'BOOKED'
                 FOR UPDATE
                """, Map.of("date", Date.valueOf(date)),
                (rs, i) -> new Booked(rs.getLong("reservation_id"), ServiceType.valueOf(rs.getString("service_type")),
                        rs.getTime("start_time").toLocalTime(), rs.getTime("end_time").toLocalTime(),
                        nullableLong(rs, "groomer_staff_id"), rs.getLong("pet_id")));
    }

    @Override
    public long insert(NewRow r) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update("""
                INSERT INTO reservation (pet_id, guardian_id, service_type, reserved_on, start_time, end_time,
                                         groomer_staff_id, memo, contact_log_id, created_by)
                VALUES (:petId, :guardianId, :service, :date, :start, :end, :groomer, :memo, :contactLogId, :staff)
                """, new MapSqlParameterSource("petId", r.petId()).addValue("guardianId", r.guardianId())
                .addValue("service", r.serviceType()).addValue("date", Date.valueOf(r.reservedOn()))
                .addValue("start", Time.valueOf(r.start())).addValue("end", Time.valueOf(r.end()))
                .addValue("groomer", r.groomerStaffId(), Types.BIGINT).addValue("memo", r.memo())
                .addValue("contactLogId", r.contactLogId(), Types.BIGINT).addValue("staff", r.staffId()),
                keys, new String[] {"reservation_id"});
        return keys.getKey().longValue();
    }

    @Override
    public void replaceVaccineTypes(long reservationId, Collection<Long> vaccineTypeIds) {
        jdbc.update("DELETE FROM reservation_vaccine_type WHERE reservation_id = :id", Map.of("id", reservationId));
        for (Long typeId : new HashSet<>(vaccineTypeIds)) {
            jdbc.update("INSERT INTO reservation_vaccine_type (reservation_id, vaccine_type_id) VALUES (:id, :typeId)",
                    Map.of("id", reservationId, "typeId", typeId));
        }
    }

    @Override
    public boolean hasOtherBooked(long petId, ServiceType serviceType, LocalDate from, long exceptId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM reservation WHERE pet_id = :petId AND service_type = :service"
                + " AND status = 'BOOKED' AND reserved_on >= :from AND reservation_id <> :exceptId",
                Map.of("petId", petId, "service", serviceType.name(), "from", Date.valueOf(from), "exceptId", exceptId),
                Integer.class);
        return n != null && n > 0;
    }

    @Override
    public int noShowCount(long guardianId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM reservation WHERE guardian_id = :guardianId AND status = 'NO_SHOW'",
                Map.of("guardianId", guardianId), Integer.class);
        return n == null ? 0 : n;
    }

    @Override
    public java.util.Set<Long> bookedVaccineTypesFrom(long petId, LocalDate from, long exceptId) {
        return new java.util.HashSet<>(jdbc.queryForList("SELECT DISTINCT rv.vaccine_type_id FROM reservation r"
                + " JOIN reservation_vaccine_type rv ON rv.reservation_id = r.reservation_id"
                + " WHERE r.pet_id = :petId AND r.service_type = 'VACCINE' AND r.status = 'BOOKED'"
                + " AND r.reserved_on >= :from AND r.reservation_id <> :exceptId",
                Map.of("petId", petId, "from", Date.valueOf(from), "exceptId", exceptId), Long.class));
    }

    @Override
    public Optional<Long> petIdOf(long reservationId) {
        return jdbc.query("SELECT pet_id FROM reservation WHERE reservation_id = :id", Map.of("id", reservationId),
                (rs, i) -> rs.getLong(1)).stream().findFirst();
    }

    @Override
    public Optional<Current> lockById(long reservationId) {
        return jdbc.query("""
                SELECT reservation_id, pet_id, service_type, reserved_on, start_time, end_time, groomer_staff_id, status
                  FROM reservation WHERE reservation_id = :id FOR UPDATE
                """, Map.of("id", reservationId),
                (rs, i) -> new Current(rs.getLong("reservation_id"), rs.getLong("pet_id"), ServiceType.valueOf(rs.getString("service_type")),
                        rs.getDate("reserved_on").toLocalDate(), rs.getTime("start_time").toLocalTime(),
                        rs.getTime("end_time").toLocalTime(), nullableLong(rs, "groomer_staff_id"),
                        ReservationStatus.valueOf(rs.getString("status"))))
                .stream().findFirst();
    }

    @Override
    public void updateTime(long reservationId, LocalDate reservedOn, LocalTime start, LocalTime end,
            Long groomerStaffId, String memo, long staffId) {
        // 날짜가 바뀌면 전날 안내를 다시 보낼 수 있게 보낸 표시를 지운다 (POL-RSV-017, #633). MySQL은 SET을 왼쪽부터 처리해
        // reserved_on을 바꾸기 전에 둬야 옛 날짜와 비교한다
        jdbc.update("""
                UPDATE reservation SET reminder_sent_at = IF(reserved_on <> :date, NULL, reminder_sent_at),
                       reserved_on = :date, start_time = :start, end_time = :end,
                       groomer_staff_id = :groomer, memo = :memo, updated_by = :staff
                 WHERE reservation_id = :id
                """, new MapSqlParameterSource("id", reservationId).addValue("date", Date.valueOf(reservedOn))
                .addValue("start", Time.valueOf(start)).addValue("end", Time.valueOf(end))
                .addValue("groomer", groomerStaffId, Types.BIGINT).addValue("memo", memo).addValue("staff", staffId));
    }

    @Override
    public void cancel(long reservationId, ReservationStatus status, LocalDateTime at, long staffId) {
        jdbc.update("""
                UPDATE reservation SET status = :status, canceled_at = :at, canceled_by = :staff, updated_by = :staff
                 WHERE reservation_id = :id
                """, new MapSqlParameterSource("id", reservationId).addValue("status", status.name())
                .addValue("at", Timestamp.valueOf(at)).addValue("staff", staffId));
    }

    @Override
    public int cancelBookedOfPet(long petId, LocalDateTime at) {
        return jdbc.update("""
                UPDATE reservation SET status = 'CANCELED', canceled_at = :at, canceled_by = NULL
                 WHERE pet_id = :pet AND status = 'BOOKED' AND reserved_on >= :today
                """, new MapSqlParameterSource("pet", petId).addValue("at", Timestamp.valueOf(at))
                .addValue("today", Date.valueOf(at.toLocalDate())));
    }

    @Override
    public int unassignGroomer(long staffId, LocalDate today) {
        return jdbc.update("UPDATE reservation SET groomer_staff_id = NULL"
                + " WHERE groomer_staff_id = :staff AND status = 'BOOKED' AND reserved_on >= :today",
                new MapSqlParameterSource("staff", staffId).addValue("today", Date.valueOf(today)));
    }

    @Override
    public void markNoShow(long reservationId, LocalDateTime at, long staffId) {
        jdbc.update("""
                UPDATE reservation SET status = 'NO_SHOW', no_show_marked_at = :at, no_show_marked_by = :staff,
                       updated_by = :staff
                 WHERE reservation_id = :id
                """, new MapSqlParameterSource("id", reservationId).addValue("at", Timestamp.valueOf(at))
                .addValue("staff", staffId));
    }

    @Override
    public List<Line> lines(LocalDate from, LocalDate to, String serviceType, Long vaccineTypeId) {
        return jdbc.query("""
                SELECT r.reservation_id, r.pet_id, p.name AS pet_name, g.name AS guardian_name, g.phone_last4,
                       r.service_type, r.reserved_on, r.start_time, r.end_time, r.groomer_staff_id,
                       s.name AS groomer_name, r.status, r.memo, r.contact_log_id
                  FROM reservation r
                  JOIN pet p ON p.pet_id = r.pet_id
                  JOIN guardian g ON g.guardian_id = r.guardian_id
                  LEFT JOIN staff s ON s.staff_id = r.groomer_staff_id
                 WHERE r.reserved_on BETWEEN :from AND :to
                   AND (:service IS NULL OR r.service_type = :service)
                   AND (:typeId IS NULL OR EXISTS (SELECT 1 FROM reservation_vaccine_type rv
                                                    WHERE rv.reservation_id = r.reservation_id
                                                      AND rv.vaccine_type_id = :typeId))
                 ORDER BY r.reserved_on, r.start_time, r.reservation_id
                """, new MapSqlParameterSource("from", Date.valueOf(from)).addValue("to", Date.valueOf(to))
                .addValue("service", serviceType, Types.VARCHAR).addValue("typeId", vaccineTypeId, Types.BIGINT),
                (rs, i) -> new Line(rs.getLong("reservation_id"), rs.getLong("pet_id"), rs.getString("pet_name"),
                        rs.getString("guardian_name"), rs.getString("phone_last4"), rs.getString("service_type"),
                        rs.getDate("reserved_on").toLocalDate(), rs.getTime("start_time").toLocalTime(),
                        rs.getTime("end_time").toLocalTime(), nullableLong(rs, "groomer_staff_id"),
                        rs.getString("groomer_name"), rs.getString("status"), rs.getString("memo"),
                        rs.getObject("contact_log_id") != null));
    }

    @Override
    public List<VaccineTypeName> vaccineTypes(Collection<Long> reservationIds) {
        if (reservationIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT rv.reservation_id, vt.vaccine_type_id, vt.name
                  FROM reservation_vaccine_type rv JOIN vaccine_type vt ON vt.vaccine_type_id = rv.vaccine_type_id
                 WHERE rv.reservation_id IN (:ids)
                 ORDER BY vt.sort_order, vt.vaccine_type_id
                """, Map.of("ids", reservationIds),
                (rs, i) -> new VaccineTypeName(rs.getLong("reservation_id"), rs.getLong("vaccine_type_id"),
                        rs.getString("name")));
    }

    @Override
    public List<Groomer> activeGroomers() {
        return jdbc.query("SELECT staff_id, name FROM staff WHERE role = 'GROOMER' AND is_active = 1 ORDER BY name, staff_id",
                Map.of(), (rs, i) -> new Groomer(rs.getLong("staff_id"), rs.getString("name")));
    }

    @Override
    public Optional<VisitInfo> visit(long visitId) {
        return jdbc.query("SELECT pet_id, service_type, vaccine_type_id, visit_date FROM visit WHERE visit_id = :id",
                Map.of("id", visitId), (rs, i) -> new VisitInfo(rs.getLong("pet_id"), rs.getString("service_type"),
                        nullableLong(rs, "vaccine_type_id"), rs.getDate("visit_date").toLocalDate()))
                .stream().findFirst();
    }

    @Override
    public Optional<Long> lockBookedForVisit(long petId, String serviceType, Long vaccineTypeId, LocalDate date) {
        return jdbc.query("""
                SELECT r.reservation_id FROM reservation r
                 WHERE r.pet_id = :petId AND r.service_type = :service AND r.reserved_on = :date AND r.status = 'BOOKED'
                   AND (:typeId IS NULL OR EXISTS (SELECT 1 FROM reservation_vaccine_type rv
                                                    WHERE rv.reservation_id = r.reservation_id
                                                      AND rv.vaccine_type_id = :typeId))
                 ORDER BY r.start_time, r.reservation_id
                 LIMIT 1
                 FOR UPDATE
                """, new MapSqlParameterSource("petId", petId).addValue("service", serviceType)
                .addValue("date", Date.valueOf(date)).addValue("typeId", vaccineTypeId, Types.BIGINT),
                (rs, i) -> rs.getLong("reservation_id")).stream().findFirst();
    }

    @Override
    public void markVisited(long reservationId, long visitId) {
        jdbc.update("UPDATE reservation SET status = 'VISITED', visit_id = :visitId WHERE reservation_id = :id",
                Map.of("id", reservationId, "visitId", visitId));
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long v = rs.getLong(column);
        return rs.wasNull() ? null : v;
    }

    @Override
    public List<ReminderTarget> findReminderTargets(LocalDate reservedOn, LocalDateTime createdBefore) {
        return jdbc.query("SELECT r.reservation_id, p.name AS pet_name, r.service_type, r.reserved_on, r.start_time,"
                + " g.phone, (SELECT IF(COUNT(*) = 1, MIN(vt.name), NULL) FROM reservation_vaccine_type rv"
                + "   JOIN vaccine_type vt ON vt.vaccine_type_id = rv.vaccine_type_id"
                + "   WHERE rv.reservation_id = r.reservation_id) AS vaccine_name"
                + " FROM reservation r JOIN pet p ON p.pet_id = r.pet_id JOIN guardian g ON g.guardian_id = r.guardian_id"
                + " WHERE r.status = 'BOOKED' AND r.reserved_on = :on AND r.reminder_sent_at IS NULL AND p.status = 'ACTIVE'"
                + " AND r.created_at <= :before AND g.sms_agreed = 1"
                + " ORDER BY r.reservation_id",
                new MapSqlParameterSource("on", Date.valueOf(reservedOn)).addValue("before",
                        Timestamp.valueOf(createdBefore)),
                (rs, n) -> new ReminderTarget(rs.getLong("reservation_id"), rs.getString("pet_name"),
                        ServiceType.valueOf(rs.getString("service_type")), rs.getDate("reserved_on").toLocalDate(),
                        rs.getTime("start_time").toLocalTime(), rs.getString("phone"), rs.getString("vaccine_name")));
    }

    @Override
    public boolean markReminderSent(long reservationId, LocalDateTime at) {
        return jdbc.update("UPDATE reservation SET reminder_sent_at = :at WHERE reservation_id = :id"
                + " AND status = 'BOOKED' AND reminder_sent_at IS NULL",
                Map.of("at", Timestamp.valueOf(at), "id", reservationId)) == 1;
    }

    @Override
    public void releaseReminder(long reservationId) {
        jdbc.update("UPDATE reservation SET reminder_sent_at = NULL WHERE reservation_id = :id", Map.of("id", reservationId));
    }}
