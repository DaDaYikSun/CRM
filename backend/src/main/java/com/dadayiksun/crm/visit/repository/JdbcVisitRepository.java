package com.dadayiksun.crm.visit.repository;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.visit.domain.ServiceType;

/** {@link VisitRepository}의 MySQL 구현. 날짜 · 시각은 백엔드가 한국 시간으로 정해 넘긴다 (DB 설계 1장). */
@Repository
public class JdbcVisitRepository implements VisitRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcVisitRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Pet> pet(long petId) {
        // FOR UPDATE: 같은 아이의 방문 저장을 트랜잭션 끝까지 한 줄로 세워, 동시에 온 같은 날 같은 종류 두 건이
        // 둘 다 existsSameDay를 통과하지 않게 한다 (PR #220 리뷰). 다른 아이 저장은 기다리지 않는다
        return jdbc.query("SELECT status, birth_date FROM pet WHERE pet_id = :id FOR UPDATE", Map.of("id", petId),
                (rs, i) -> new Pet(PetStatus.valueOf(rs.getString("status")), rs.getDate("birth_date").toLocalDate())).stream().findFirst();
    }

    @Override
    public boolean isSelectableVaccineType(long vaccineTypeId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM vaccine_type WHERE vaccine_type_id = :id AND is_active = 1",
                Map.of("id", vaccineTypeId), Integer.class);
        return n != null && n > 0;
    }

    @Override
    public boolean existsSameDay(long petId, ServiceType serviceType, Long vaccineTypeId, LocalDate visitDate) {
        Integer n = jdbc.queryForObject("""
                SELECT COUNT(*) FROM visit
                 WHERE pet_id = :petId AND service_type = :service AND visit_date = :date
                   AND vaccine_type_id <=> :typeId
                """, new MapSqlParameterSource("petId", petId).addValue("service", serviceType.name())
                .addValue("date", Date.valueOf(visitDate)).addValue("typeId", vaccineTypeId, Types.BIGINT),
                Integer.class);
        return n != null && n > 0;
    }

    @Override
    public Optional<Saved> findByRequestKey(String requestKey) {
        return jdbc.query("""
                SELECT visit_id, pet_id, service_type, vaccine_type_id, visit_date, memo, brought_by_phone
                  FROM visit WHERE request_key = :key
                """, Map.of("key", requestKey),
                (rs, i) -> new Saved(rs.getLong("visit_id"), rs.getLong("pet_id"),
                        ServiceType.valueOf(rs.getString("service_type")), (Long) rs.getObject("vaccine_type_id"),
                        rs.getDate("visit_date").toLocalDate(), rs.getString("memo"), rs.getString("brought_by_phone")))
                .stream().findFirst();
    }

    @Override
    public long insert(Row r) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.getJdbcTemplate().update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                    INSERT INTO visit (pet_id, service_type, vaccine_type_id, visit_date, memo, created_by, created_at,
                                       brought_by_phone, request_key)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, r.petId());
            ps.setString(2, r.serviceType().name());
            if (r.vaccineTypeId() == null) {
                ps.setNull(3, Types.BIGINT);
            } else {
                ps.setLong(3, r.vaccineTypeId());
            }
            ps.setDate(4, Date.valueOf(r.visitDate()));
            ps.setString(5, r.memo());
            ps.setLong(6, r.createdBy());
            ps.setTimestamp(7, Timestamp.valueOf(r.createdAt()));
            ps.setString(8, r.broughtByPhone());
            ps.setString(9, r.requestKey());
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    @Override
    public List<LineRow> lines(long petId, Collection<String> serviceTypes) {
        if (serviceTypes.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT v.visit_id, v.service_type, vt.name AS vaccine_type_name, v.visit_date, v.memo,
                       st.name AS staff_name, v.created_at, v.is_edited, v.created_by, v.brought_by_phone
                  FROM visit v
                  JOIN staff st ON st.staff_id = v.created_by
                  LEFT JOIN vaccine_type vt ON vt.vaccine_type_id = v.vaccine_type_id
                 WHERE v.pet_id = :petId AND v.service_type IN (:types)
                """, new MapSqlParameterSource("petId", petId).addValue("types", serviceTypes),
                (rs, i) -> new LineRow(rs.getLong("visit_id"), ServiceType.valueOf(rs.getString("service_type")),
                        rs.getString("vaccine_type_name"), rs.getDate("visit_date").toLocalDate(), rs.getString("memo"),
                        rs.getString("staff_name"), rs.getTimestamp("created_at").toLocalDateTime(),
                        rs.getBoolean("is_edited"), rs.getLong("created_by"), rs.getString("brought_by_phone")));
    }

    @Override
    public Optional<EditTarget> forEdit(long visitId) {
        return jdbc.query("""
                SELECT visit_id, service_type, memo, brought_by_phone, created_by, created_at, is_edited
                  FROM visit WHERE visit_id = :id FOR UPDATE
                """, Map.of("id", visitId),
                (rs, i) -> new EditTarget(rs.getLong("visit_id"), ServiceType.valueOf(rs.getString("service_type")), rs.getString("memo"),
                        rs.getString("brought_by_phone"), rs.getLong("created_by"),
                        rs.getTimestamp("created_at").toLocalDateTime(), rs.getBoolean("is_edited")))
                .stream().findFirst();
    }

    @Override
    public void updateEdited(long visitId, String memo, String broughtByPhone, long staffId) {
        jdbc.update("""
                UPDATE visit SET memo = :memo, brought_by_phone = :phone, is_edited = 1, updated_by = :staff
                 WHERE visit_id = :id
                """, new MapSqlParameterSource("id", visitId).addValue("memo", memo)
                .addValue("phone", broughtByPhone).addValue("staff", staffId));
    }
}
