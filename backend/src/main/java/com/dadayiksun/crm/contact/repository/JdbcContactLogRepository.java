package com.dadayiksun.crm.contact.repository;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

/** 기록한 직원 · 시간은 서버가 붙인다 (POL-CNT-003, NFR-DATA-002). */
@Repository
public class JdbcContactLogRepository implements ContactLogRepository {

    private final JdbcTemplate jdbc;

    public JdbcContactLogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public long insert(Row r) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                    INSERT INTO contact_log (contact_group_id, guardian_id, pet_id, schedule_id, method, result,
                                             talked_with, memo, next_contact_date, contacted_at, created_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, r.groupId());
            ps.setLong(2, r.guardianId());
            ps.setLong(3, r.petId());
            ps.setLong(4, r.scheduleId());
            ps.setString(5, r.method());
            ps.setString(6, r.result());
            ps.setString(7, r.talkedWith());
            ps.setString(8, r.memo());
            ps.setDate(9, r.nextContactDate() == null ? null : Date.valueOf(r.nextContactDate()));
            ps.setTimestamp(10, Timestamp.valueOf(r.contactedAt()));
            ps.setLong(11, r.createdBy());
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    @Override
    public void markConverted(long contactLogId, long visitId) {
        jdbc.update("UPDATE contact_log SET is_converted = 1, converted_visit_id = ? WHERE contact_log_id = ?",
                visitId, contactLogId);
    }

    @Override
    public void clearConverted(long scheduleId) {
        jdbc.update("UPDATE contact_log SET is_converted = 0, converted_visit_id = NULL WHERE schedule_id = ? AND is_converted = 1",
                scheduleId);
    }

    @Override
    public void insertMockSms(MockSmsRow r) {
        jdbc.update("""
                INSERT INTO contact_log (contact_group_id, guardian_id, pet_id, schedule_id, method, is_mock_sms,
                                         sms_template, sms_body, contacted_at, created_by)
                VALUES (?, ?, ?, ?, 'SMS', 1, ?, ?, ?, ?)
                """, r.groupId(), r.guardianId(), r.petId(), r.scheduleId(), r.template(), r.body(),
                Timestamp.valueOf(r.contactedAt()), r.createdBy());
    }
}
