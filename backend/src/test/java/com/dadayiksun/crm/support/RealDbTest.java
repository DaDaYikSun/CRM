package com.dadayiksun.crm.support;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.dadayiksun.crm.CrmApplication;

/**
 * 실제 MySQL 8.0 조회 테스트들이 같이 쓰는 바탕 (#325, #234 후속). DB 연결은 {@link TestDatabase}.
 * 상속하는 테스트는 {@code @Tag("db")}와 {@code @EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")}를 붙인다
 * (도커 · TEST_DB_URL이 없으면 건너뜀). 모두 같은 설정이라 Spring 테스트 컨텍스트 하나를 같이 쓴다.
 *
 * <p>테스트는 행을 지우지 않는다. 테스트마다 직원 · 보호자 · 아이 · 주기를 새로 만들고 그 ID로만 확인한다.
 * 전체를 읽는 조회(대상 후보 · 번호 오류 모음)는 결과에서 이 테스트가 만든 ID만 골라 본다.
 *
 * <p>이름이 {@code ...Test}로 끝나는 까닭: 앱 설정 {@link App}의 스캔 제외 규칙({@code .*Test\$.*})이
 * 이 클래스 안의 {@code App}도 거르게 하려고. 추상 클래스라 JUnit이 직접 돌리지 않는다.
 */
@SpringBootTest(classes = RealDbTest.App.class)
public abstract class RealDbTest {

    /**
     * {@code ContactTransactionDbTest.App}과 같은 앱 설정: 앱 전체를 띄우되 테스트 폴더의 시험용 빈
     * (다른 테스트 안의 Controller · @Configuration, {@code ProbeController})은 뺀다.
     * {@code @SpringBootConfiguration}이 아니라 {@code @Configuration}이라 슬라이스 테스트(@WebMvcTest)가 앱 설정으로 집지 않는다.
     */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @AutoConfigurationPackage(basePackageClasses = CrmApplication.class)
    @ConfigurationPropertiesScan(basePackageClasses = CrmApplication.class)
    @ComponentScan(basePackageClasses = CrmApplication.class, excludeFilters = {
            @ComponentScan.Filter(type = FilterType.REGEX, pattern = {".*Test\\$.*", ".*\\.ProbeController"}),
            @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = CrmApplication.class)})
    public static class App {
    }

    /** MySQL 오류 3572: NOWAIT 잠금 읽기가 다른 트랜잭션의 잠금에 걸림 (ER_LOCK_NOWAIT) */
    private static final int ER_LOCK_NOWAIT = 3572;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry);
    }

    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected DataSource dataSource;
    @Autowired
    protected PlatformTransactionManager txManager;

    /** 서비스 · 저장소 호출을 한 트랜잭션에 묶는다 (잠금이 트랜잭션 끝까지 남는지 볼 때) */
    protected TransactionTemplate tx() {
        return new TransactionTemplate(txManager);
    }

    // ---------------------------------------------------------------- 행 만들기 (가짜 이름 · 010-0000-0000 형식)

    protected long staff(String name) {
        // 비밀번호 해시 자리는 로그인하지 않는 테스트용 값 (실제 비밀번호 아님)
        return insert("INSERT INTO staff (login_id, password_hash, name, role) VALUES (?, 'not-a-hash', ?, 'DESK')",
                "dbtest-" + UUID.randomUUID().toString().substring(0, 12), name);
    }

    protected long guardian(long createdBy, String phoneStatus) {
        return insert("""
                INSERT INTO guardian (name, name_chosung, phone, phone_status, phone_checked_at, privacy_agreed,
                                      sms_agreed, created_by)
                VALUES ('김보호', 'ㄱㅂㅎ', '01000000000', ?, '2026-11-01', 1, 1, ?)
                """, phoneStatus, createdBy);
    }

    protected long pet(long guardianId, String name, long createdBy) {
        Long breedId = jdbc.queryForObject("SELECT MIN(breed_id) FROM breed", Long.class);
        Long coatTypeId = jdbc.queryForObject("SELECT coat_type_id FROM coat_type WHERE code = 'MEDIUM'", Long.class);
        return insert("""
                INSERT INTO pet (guardian_id, name, name_chosung, breed_id, coat_type_id, birth_date, created_by)
                VALUES (?, ?, 'ㅂㄹ', ?, ?, '2023-05-02', ?)
                """, guardianId, name, breedId, coatTypeId, createdBy);
    }

    protected void rainbow(long petId) {
        jdbc.update("UPDATE pet SET status = 'RAINBOW', rainbow_at = '2026-11-01 10:00:00' WHERE pet_id = ?", petId);
    }

    protected long groomingSchedule(long petId, LocalDate due) {
        return insert("INSERT INTO schedule (pet_id, service_type, due_date, miss_threshold_days) VALUES (?, 'GROOMING', ?, 14)",
                petId, due);
    }

    protected long vaccineSchedule(long petId, String vaccineCode, LocalDate due, LocalDate missedAt) {
        Long typeId = jdbc.queryForObject("SELECT vaccine_type_id FROM vaccine_type WHERE code = ?", Long.class,
                vaccineCode);
        return insert("""
                INSERT INTO schedule (pet_id, service_type, vaccine_type_id, due_date, missed_at, miss_threshold_days)
                VALUES (?, 'VACCINE', ?, ?, ?, 14)
                """, petId, typeId, due, missedAt);
    }

    protected long groomingVisit(long petId, LocalDate day, long createdBy) {
        return insert("INSERT INTO visit (pet_id, service_type, visit_date, created_by) VALUES (?, 'GROOMING', ?, ?)",
                petId, day, createdBy);
    }

    /** 전화 연락 결과 한 줄. 같은 시각 행은 넣은 순서대로 ID가 커진다 */
    protected long phoneContact(long scheduleId, String result, LocalDateTime at, long createdBy) {
        return insert("""
                INSERT INTO contact_log (contact_group_id, guardian_id, pet_id, schedule_id, method, result,
                                         contacted_at, created_by)
                SELECT ?, p.guardian_id, s.pet_id, s.schedule_id, 'PHONE', ?, ?, ?
                  FROM schedule s JOIN pet p ON p.pet_id = s.pet_id WHERE s.schedule_id = ?
                """, UUID.randomUUID().toString(), result, at, createdBy, scheduleId);
    }

    /** 2일차 모의 발송 행 (결과 없음) */
    protected long mockSms(long scheduleId, LocalDateTime at, long createdBy) {
        return insert("""
                INSERT INTO contact_log (contact_group_id, guardian_id, pet_id, schedule_id, method, is_mock_sms,
                                         sms_template, sms_body, contacted_at, created_by)
                SELECT ?, p.guardian_id, s.pet_id, s.schedule_id, 'SMS', 1, 'GROOMING', '테스트 문구', ?, ?
                  FROM schedule s JOIN pet p ON p.pet_id = s.pet_id WHERE s.schedule_id = ?
                """, UUID.randomUUID().toString(), at, createdBy, scheduleId);
    }

    protected long insert(String sql, Object... args) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    // ---------------------------------------------------------------- 잠금 확인

    /**
     * 다른 연결(다른 트랜잭션)에서 그 행을 {@code FOR UPDATE NOWAIT}로 잠가 본다. 이미 누가 잠갔으면 true.
     * 스프링 트랜잭션에 묶이지 않게 DataSource에서 연결을 따로 받는다 (같은 스레드에서 불러도 다른 연결).
     */
    protected boolean lockedElsewhere(String table, String idColumn, Object id) {
        return tryLock(table, idColumn, id, "FOR UPDATE NOWAIT");
    }

    /**
     * 다른 연결에서 {@code FOR SHARE NOWAIT}로 읽어 본다. 누가 배타 잠금(FOR UPDATE · 쓰기)을 걸었을 때만 true.
     * 공유 잠금(FOR SHARE)끼리는 막히지 않으므로 '다른 쓰기를 막는 잠금이 있는지'만 본다.
     */
    protected boolean writeLockedElsewhere(String table, String idColumn, Object id) {
        return tryLock(table, idColumn, id, "FOR SHARE NOWAIT");
    }

    private boolean tryLock(String table, String idColumn, Object id, String lockClause) {
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT 1 FROM " + table + " WHERE " + idColumn + " = ? " + lockClause)) {
                ps.setObject(1, id);
                ps.executeQuery().close();
                return false;
            } catch (SQLException e) {
                if (e.getErrorCode() == ER_LOCK_NOWAIT) {
                    return true;
                }
                throw e;
            } finally {
                c.rollback();
                c.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    protected static boolean bool(Object tinyint) {
        return tinyint instanceof Boolean b ? b : ((Number) tinyint).intValue() == 1;
    }
}
