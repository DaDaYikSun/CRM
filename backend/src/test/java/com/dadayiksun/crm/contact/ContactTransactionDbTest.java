package com.dadayiksun.crm.contact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.CrmApplication;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.contact.dto.SaveContactRequest;
import com.dadayiksun.crm.contact.repository.JdbcContactLogRepository;
import com.dadayiksun.crm.contact.service.ContactEditService;
import com.dadayiksun.crm.contact.service.ContactSaveService;
import com.dadayiksun.crm.support.TestDatabase;
import com.dadayiksun.crm.target.domain.TargetCandidate;
import com.dadayiksun.crm.target.repository.TargetCandidateQuery;
import com.dadayiksun.crm.visit.dto.RecordVisitRequest;
import com.dadayiksun.crm.visit.service.VisitService;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 실제 MySQL 8.0으로 트랜잭션 경계를 확인한다 (#234, #154 후속, NFR-DATA-002 · POL-ERR-002).
 * 다른 연락 테스트는 메모리 Fake라 SQL과 되돌림을 보지 못한다 (PR #202 · #232 리뷰).
 *
 * <ul>
 *   <li>K21: 연락 결과 저장 + 2일차 모의 발송 기록은 한 트랜잭션. 모의 발송 INSERT가 실패하면 연락 결과 행 · 주기 연락 상태도 남지 않는다</li>
 *   <li>K13: '방문 기록됨' → cycle 주기 완료(DONE) → contact 전환 표시가 한 트랜잭션에서 순서대로 돈다. 전환 표시가 실패하면 방문 저장도 되돌아간다</li>
 *   <li>#326: S-03 '처리됨' 줄은 같은 시각의 모의 발송 행보다 결과 행을 보인다 (FR-TGT-004)</li>
 *   <li>#326: 연락 기록 수정도 방문 저장의 전환 표시처럼 schedule → contact_log 순서로 잠근다 (교착 방지, FR-COM-004)</li>
 *   <li>#326: 수정의 '마지막 결과' 판정은 주기 잠금을 기다리는 동안 커밋된 결과까지 본다 (C12)</li>
 * </ul>
 *
 * 실패는 가짜 예외가 아니라 DB가 낸 오류로 만든다: 없는 schedule · visit ID를 넣어 외래 키 위반을 일으킨다 ({@link FailingContactLogRepository}).
 * 테스트마다 보호자 · 아이 · 미용 주기를 새로 만들고 그 ID로만 확인한다 (지우지 않음). DB 연결은 {@link TestDatabase}.
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
@SpringBootTest(classes = {ContactTransactionDbTest.App.class, ContactTransactionDbTest.Config.class})
class ContactTransactionDbTest {

    /**
     * 앱 전체를 띄우되, 테스트 폴더의 시험용 빈(다른 테스트 안의 Controller, @Configuration, {@code ProbeController})은 뺀다.
     * 기본 스캔은 테스트 클래스도 줍는데, ProbeController가 {@code POST /api/contacts}를 겹쳐 앱이 뜨지 않았다
     * (Ambiguous mapping, PR #309 첫 실제 실행). 그래서 CrmApplication과 같은 설정을 쓰고 스캔에서 시험용만 거른다
     */
    @Configuration(proxyBeanMethods = false) // @SpringBootConfiguration이면 같은 패키지 아래 슬라이스 테스트(@WebMvcTest)가 이것을 앱 설정으로 집는다
    @EnableAutoConfiguration
    @AutoConfigurationPackage(basePackageClasses = CrmApplication.class) // JPA 엔티티 · Repository를 앱 전체 패키지에서 찾게 (이 클래스는 contact 패키지 안에 있다)
    @ConfigurationPropertiesScan(basePackageClasses = CrmApplication.class)
    @ComponentScan(basePackageClasses = CrmApplication.class, excludeFilters = {
            @ComponentScan.Filter(type = FilterType.REGEX, pattern = {".*Test\\$.*", ".*\\.ProbeController"}),
            @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = CrmApplication.class)})
    static class App {
    }

    /** 미용 예정일. 이 날 1일차, 다음 날 2일차 '전화 안 받음' */
    private static final LocalDate DUE = LocalDate.of(2026, 12, 1);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry);
    }

    /** 빈으로 두지 않는다. java.time.Clock 빈이 생기면 앱의 다른 곳에 주입될 수 있어서 */
    private static final MutableClock clock = new MutableClock(new AtomicReference<>(Instant.now()), KstClock.ZONE);

    @TestConfiguration
    static class Config {

        /** 앱의 KstClock 대신 테스트가 날짜를 정한다 ('오늘' · 연락 시각 · 방문일 검사) */
        @Bean
        @Primary
        KstClock testKstClock() {
            return new KstClock(clock);
        }

        @Bean
        @Primary
        FailingContactLogRepository failingContactLogRepository(JdbcTemplate jdbc) {
            return new FailingContactLogRepository(jdbc);
        }
    }

    @Autowired
    private ContactSaveService contacts;
    @Autowired
    private VisitService visits;
    @Autowired
    private FailingContactLogRepository logs;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private TargetCandidateQuery targets;
    @Autowired
    private ContactEditService edits;
    @Autowired
    private DataSource dataSource;

    private long staffId;
    private long guardianId;
    private long petId;
    private long scheduleId;

    @BeforeEach
    void setUp() {
        FailingContactLogRepository.failMockSms = false;
        FailingContactLogRepository.failMarkConverted = false;
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        // 비밀번호 해시 자리는 로그인하지 않는 테스트용 값 (실제 비밀번호 아님)
        staffId = insert("INSERT INTO staff (login_id, password_hash, name, role) VALUES (?, 'not-a-hash', '테스트직원', 'DESK')",
                "dbtest-" + suffix);
        guardianId = insert("""
                INSERT INTO guardian (name, name_chosung, phone, phone_checked_at, privacy_agreed, sms_agreed, created_by)
                VALUES ('김보호', 'ㄱㅂㅎ', '01000000000', '2026-11-01', 1, 1, ?)
                """, staffId);
        Long breedId = jdbc.queryForObject("SELECT MIN(breed_id) FROM breed", Long.class);
        Long coatTypeId = jdbc.queryForObject("SELECT coat_type_id FROM coat_type WHERE code = 'MEDIUM'", Long.class);
        petId = insert("""
                INSERT INTO pet (guardian_id, name, name_chosung, breed_id, coat_type_id, birth_date, created_by)
                VALUES (?, '보리', 'ㅂㄹ', ?, ?, '2023-05-02', ?)
                """, guardianId, breedId, coatTypeId, staffId);
        scheduleId = insert("""
                INSERT INTO schedule (pet_id, service_type, due_date, miss_threshold_days)
                VALUES (?, 'GROOMING', ?, 14)
                """, petId, DUE);
    }

    @AfterEach
    void resetFailures() {
        FailingContactLogRepository.failMockSms = false;
        FailingContactLogRepository.failMarkConverted = false;
    }

    // ---------------------------------------------------------------- 연락 저장 + 2일차 모의 발송 (K21)

    @Test
    void 이틀째_전화_안_받음이면_연락_결과와_모의_발송_기록이_함께_커밋된다() {
        noAnswerOn(DUE);
        noAnswerOn(DUE.plusDays(1));

        Map<String, Object> s = schedule();
        assertThat(s.get("contact_state")).isEqualTo("CLOSED");
        assertThat(((Number) s.get("no_answer_count")).intValue()).isEqualTo(2);
        assertThat(s.get("next_contact_date")).isNull();

        List<Map<String, Object>> rows = contactRows();
        assertThat(rows).extracting(r -> r.get("method"), r -> r.get("result"), r -> bool(r.get("is_mock_sms")))
                .containsExactly(
                        tuple("PHONE", "NO_ANSWER", false),
                        tuple("PHONE", "NO_ANSWER", false),
                        tuple("SMS", null, true));
        Map<String, Object> sms = rows.get(2);
        assertThat(sms.get("sms_template")).isEqualTo("GROOMING");
        // {예정일}은 정책 4-3 형식 'M월 D일' (#227, #180 MessageRenderer). 지난 예정일이라 '(지남)'이 붙는다
        assertThat((String) sms.get("sms_body")).contains("보리").contains(DUE.getMonthValue() + "월 " + DUE.getDayOfMonth() + "일").doesNotContain("{");
        // 모의 발송 행은 2일차 연락 행과 같은 묶음 · 같은 시각 (MockSmsWriter)
        assertThat(sms.get("contact_group_id")).isEqualTo(rows.get(1).get("contact_group_id"));
        assertThat(sms.get("contacted_at")).isEqualTo(rows.get(1).get("contacted_at"));
    }

    @Test
    void 모의_발송_INSERT가_실패하면_그날_연락_결과와_주기_연락_상태가_모두_되돌아간다() {
        noAnswerOn(DUE);
        Map<String, Object> before = schedule();
        FailingContactLogRepository.failMockSms = true;

        clock.set(DUE.plusDays(1).atTime(10, 0));
        assertThatThrownBy(() -> contacts.save(noAnswer(), staffId))
                .isInstanceOf(DataIntegrityViolationException.class);

        // 2일차 연락 행도, 모의 발송 행도 없다. 1일차 행만 남는다
        assertThat(contactRows()).hasSize(1)
                .allSatisfy(r -> assertThat(bool(r.get("is_mock_sms"))).isFalse());
        // 주기 연락 상태는 1일차 뒤 그대로 (CLOSED가 되지 않음)
        Map<String, Object> after = schedule();
        assertThat(after.get("contact_state")).isEqualTo("NO_ANSWER");
        assertThat(after.get("no_answer_count")).isEqualTo(before.get("no_answer_count"));
        assertThat(after.get("next_contact_date")).isEqualTo(before.get("next_contact_date"));

        // 되돌린 뒤 다시 저장하면 정상으로 끝난다 (POL-ERR-002: 실패 뒤 다시 저장 가능)
        FailingContactLogRepository.failMockSms = false;
        contacts.save(noAnswer(), staffId);
        assertThat(schedule().get("contact_state")).isEqualTo("CLOSED");
        assertThat(contactRows()).hasSize(3);
    }

    @Test
    void 이미_저장된_긴_문구로_채운_문자가_1000자를_넘어도_2일차_연락_저장이_커밋된다() {
        // #321: 검사 전에 저장된 채우기 전 1000자 문구 + 병원 이름 100자. 자르지 않으면 sms_body VARCHAR(1000) INSERT가 실패한다
        String beforeBody = jdbc.queryForObject("SELECT body FROM message_template WHERE template_code = 'GROOMING'", String.class);
        String beforeName = jdbc.queryForObject("SELECT setting_value FROM setting WHERE setting_key = 'HOSPITAL_NAME'", String.class);
        try {
            jdbc.update("UPDATE message_template SET body = ? WHERE template_code = 'GROOMING'",
                    "{병원 이름}{아이 이름}{예정일}" + "나".repeat(981));
            jdbc.update("UPDATE setting SET setting_value = ? WHERE setting_key = 'HOSPITAL_NAME'", "가".repeat(100));

            noAnswerOn(DUE);
            noAnswerOn(DUE.plusDays(1));

            assertThat(schedule().get("contact_state")).isEqualTo("CLOSED");
            List<Map<String, Object>> rows = contactRows();
            assertThat(rows).hasSize(3);
            String body = (String) rows.get(2).get("sms_body");
            assertThat(body.codePointCount(0, body.length())).isEqualTo(1000);
            assertThat(body).startsWith("가".repeat(100) + "보리");
        } finally {
            jdbc.update("UPDATE message_template SET body = ? WHERE template_code = 'GROOMING'", beforeBody);
            jdbc.update("UPDATE setting SET setting_value = ? WHERE setting_key = 'HOSPITAL_NAME'", beforeName);
        }
    }

    // ---------------------------------------------------------------- 방문 → 주기 완료 → 전환 표시 (K13)

    @Test
    void 예정일_14일째_방문이면_주기가_완료되고_마지막_연락인_문자_행이_전환된다() {
        noAnswerOn(DUE);
        noAnswerOn(DUE.plusDays(1));

        long visitId = groomingVisitOn(DUE.plusDays(14));

        Map<String, Object> s = schedule();
        assertThat(s.get("status")).isEqualTo("DONE");
        assertThat(((Number) s.get("done_visit_id")).longValue()).isEqualTo(visitId);
        // 다음 미용 주기가 새로 열린다 (cycle)
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM schedule WHERE pet_id = ? AND service_type = 'GROOMING' AND status = 'OPEN'",
                Integer.class, petId)).isEqualTo(1);

        // 가장 늦은 연락 1건만 전환 (POL-MISS-006). 2일차 문자 행이 전화 행과 시각이 같아 ID가 더 큰 문자 행 (PR #232 리뷰)
        List<Map<String, Object>> rows = contactRows();
        assertThat(rows).filteredOn(r -> bool(r.get("is_converted"))).singleElement().satisfies(r -> {
            assertThat(bool(r.get("is_mock_sms"))).isTrue();
            assertThat(((Number) r.get("converted_visit_id")).longValue()).isEqualTo(visitId);
        });
    }

    @Test
    void 예정일_15일째_방문은_주기는_완료되지만_전환이_아니다() {
        noAnswerOn(DUE);

        groomingVisitOn(DUE.plusDays(15));

        assertThat(schedule().get("status")).isEqualTo("DONE");
        assertThat(contactRows()).noneMatch(r -> bool(r.get("is_converted")));
    }

    @Test
    void 전환_표시가_실패하면_방문_저장과_주기_완료도_되돌아간다() {
        noAnswerOn(DUE);
        FailingContactLogRepository.failMarkConverted = true;

        clock.set(DUE.plusDays(3).atTime(15, 0));
        assertThatThrownBy(() -> visits.record(petId, groomingVisit(DUE.plusDays(3)), new CurrentStaff(staffId, Role.DESK)))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM visit WHERE pet_id = ?", Integer.class, petId)).isZero();
        Map<String, Object> s = schedule();
        assertThat(s.get("status")).isEqualTo("OPEN");
        assertThat(s.get("done_visit_id")).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM schedule WHERE pet_id = ?", Integer.class, petId))
                .isEqualTo(1);
        assertThat(contactRows()).noneMatch(r -> bool(r.get("is_converted")));
    }

    // ---------------------------------------------------------------- '처리됨' 줄 (FR-TGT-004, #326)

    @Test
    void 같은_시각에_결과_행과_모의_발송_행이_있으면_처리됨에는_결과_행이_보인다() {
        noAnswerOn(DUE);
        noAnswerOn(DUE.plusDays(1)); // 2일차 전화 행과 모의 발송 행(result NULL)이 같은 시각, 문자 행 ID가 더 크다

        TargetCandidate line = targets.findOpenCandidates(DUE.plusDays(1), DUE.plusDays(7)).stream()
                .filter(c -> c.scheduleId() == scheduleId).findFirst().orElseThrow();
        assertThat(line.lastToday().method()).isEqualTo("PHONE");
        assertThat(line.lastToday().result()).isEqualTo("NO_ANSWER");
    }

    // ---------------------------------------------------------------- 잠금 순서 (FR-COM-004, #326)

    @Test
    void 연락_기록_수정은_주기를_먼저_잠가_방문_전환_표시와_순서가_같다() throws Exception {
        noAnswerOn(DUE);
        long logId = ((Number) contactRows().get(0).get("contact_log_id")).longValue();
        LocalDate moved = DUE.plusDays(2);

        try (Connection visit = dataSource.getConnection()) {
            visit.setAutoCommit(false);
            // 방문 저장의 전환 표시처럼 다른 트랜잭션이 주기를 먼저 잠근다 (cycle 주기 완료 → contact_log)
            lock(visit, "SELECT schedule_id FROM schedule WHERE schedule_id = ? FOR UPDATE", scheduleId);
            // 다음 연락 예정일 수정은 연락 행 · 주기 둘 다 잠근다
            CompletableFuture<ContactEditService.Response> edit = CompletableFuture.supplyAsync(() -> edits.edit(
                    logId, json.valueToTree(Map.of("nextContactDate", moved.toString())), staffId));
            awaitScheduleLockWait(edit);

            // 수정이 연락 행을 먼저 잠갔다면 여기서 바로 실패한다 (예전 순서는 이 다음 단계에서 교착)
            lock(visit, "SELECT contact_log_id FROM contact_log WHERE contact_log_id = ? FOR UPDATE NOWAIT", logId);
            assertThat(edit).isNotDone();
            visit.commit();

            assertThat(edit.get(10, TimeUnit.SECONDS).edited()).isTrue();
        }
        assertThat(schedule().get("next_contact_date").toString()).isEqualTo(moved.toString());
    }

    @Test
    void 수정이_주기_잠금을_기다리는_동안_새_결과가_커밋되면_주기_다음_연락일을_덮어쓰지_않는다() throws Exception {
        noAnswerOn(DUE);
        long logId = ((Number) contactRows().get(0).get("contact_log_id")).longValue();
        LocalDate newer = DUE.plusDays(5);

        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            // 다른 직원의 연락 저장처럼 주기를 먼저 잠근다
            lock(other, "SELECT schedule_id FROM schedule WHERE schedule_id = ? FOR UPDATE", scheduleId);
            CompletableFuture<ContactEditService.Response> edit = CompletableFuture.supplyAsync(() -> edits.edit(
                    logId, json.valueToTree(Map.of("nextContactDate", DUE.plusDays(2).toString())), staffId));
            awaitScheduleLockWait(edit);

            // 수정이 기다리는 동안 같은 주기에 더 늦은 '전화 안 받음'이 저장되고 주기 다음 연락일이 바뀐다
            update(other, """
                    INSERT INTO contact_log (contact_group_id, guardian_id, pet_id, schedule_id, method, result,
                                             next_contact_date, contacted_at, created_by)
                    VALUES (?, ?, ?, ?, 'PHONE', 'NO_ANSWER', ?, ?, ?)
                    """, UUID.randomUUID().toString(), guardianId, petId, scheduleId, newer, DUE.atTime(11, 0), staffId);
            update(other, "UPDATE schedule SET next_contact_date = ? WHERE schedule_id = ?", newer, scheduleId);
            other.commit();

            assertThat(edit.get(10, TimeUnit.SECONDS).edited()).isTrue();
        }
        // 고친 행은 더 이상 마지막 결과가 아니라 주기는 새 결과의 날짜를 따른다 (C12)
        assertThat(schedule().get("next_contact_date").toString()).isEqualTo(newer.toString());
    }

    private static void update(Connection con, String sql, Object... args) throws Exception {
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            ps.executeUpdate();
        }
    }

    private static void lock(Connection con, String sql, long id) throws Exception {
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.executeQuery().close();
        }
    }

    /** 수정 작업을 돌리는 스레드의 호출 스택 (어디서 멈췄는지 보려고) */
    private static String editThreads() {
        StringBuilder b = new StringBuilder();
        Thread.getAllStackTraces().forEach((t, stack) -> {
            String s = java.util.Arrays.stream(stack).map(StackTraceElement::toString)
                    .collect(java.util.stream.Collectors.joining("\n    at "));
            if (s.contains("ContactEditService")) {
                b.append(t.getName()).append(" ").append(t.getState()).append("\n    at ").append(s).append("\n");
            }
        });
        return b.length() == 0 ? "(수정 작업 스레드 없음)" : b.toString();
    }

    /**
     * 수정 트랜잭션이 주기 잠금 쿼리(FOR UPDATE OF s)를 서버에서 실행하며 멈출 때까지 기다린다. 10초 안에 안 되면 실패.
     * 아직 시작하지 않은 작업을 '기다리는 중'으로 착각하지 않게 sleep 대신 서버의 실행 중 쿼리(processlist)를 본다
     * (두 연결이 같은 계정이라 PROCESS 권한 없이 보인다). innodb_trx의 LOCK WAIT는 CI MySQL 8.0에서 이 대기를 보이지 않아 processlist를 쓴다
     */
    private void awaitScheduleLockWait(CompletableFuture<?> edit) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (edit.isDone()) { // 잠금까지 가기 전에 끝났으면 그 이유를 보인다
                try {
                    edit.join();
                    throw new AssertionError("수정 트랜잭션이 주기 잠금을 기다리지 않고 끝났다");
                } catch (java.util.concurrent.CompletionException e) {
                    throw new AssertionError("수정 트랜잭션이 잠금 전에 실패했다: " + e.getCause(), e.getCause());
                }
            }
            Integer waiting = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.processlist
                     WHERE command = 'Query' AND info LIKE '%FOR UPDATE OF s%' AND info NOT LIKE '%processlist%'
                    """, Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("수정 트랜잭션이 10초 안에 주기 잠금을 기다리지 않았다. processlist: "
                + jdbc.queryForList("SELECT id, command, state, info FROM information_schema.processlist")
                + "\n" + editThreads());
    }

    // ---------------------------------------------------------------- 도움 함수

    private void noAnswerOn(LocalDate day) {
        clock.set(day.atTime(10, 0));
        contacts.save(noAnswer(), staffId);
    }

    private SaveContactRequest noAnswer() {
        return new SaveContactRequest(guardianId, "PHONE", null, null, null,
                List.of(new SaveContactRequest.Item(scheduleId, "NO_ANSWER")), null);
    }

    private long groomingVisitOn(LocalDate day) {
        clock.set(day.atTime(15, 0));
        return visits.record(petId, groomingVisit(day), new CurrentStaff(staffId, Role.DESK));
    }

    /** JSON으로 만든다. 입력 칸이 늘어도(#178 데려온 사람 번호 등) 이 테스트를 고치지 않게 */
    private RecordVisitRequest groomingVisit(LocalDate day) {
        try {
            return json.readValue("{\"serviceType\":\"GROOMING\",\"visitDate\":\"" + day + "\"}",
                    RecordVisitRequest.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Object> schedule() {
        return jdbc.queryForMap("""
                SELECT status, done_visit_id, contact_state, no_answer_count, next_contact_date
                  FROM schedule WHERE schedule_id = ?
                """, scheduleId);
    }

    private List<Map<String, Object>> contactRows() {
        return jdbc.queryForList("""
                SELECT contact_log_id, contact_group_id, method, result, is_mock_sms, sms_template, sms_body,
                       contacted_at, is_converted, converted_visit_id
                  FROM contact_log WHERE schedule_id = ? ORDER BY contact_log_id
                """, scheduleId);
    }

    private static boolean bool(Object tinyint) {
        return tinyint instanceof Boolean b ? b : ((Number) tinyint).intValue() == 1;
    }

    private long insert(String sql, Object... args) {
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

    /**
     * 실제 저장소에 실패 스위치만 붙였다. 켜면 없는 ID(-1)로 SQL을 보내 MySQL 외래 키 위반을 일으킨다.
     * {@code @Primary}라 ContactSaveService · MockSmsWriter · ContactConversionListener가 모두 이것을 쓴다.
     */
    static class FailingContactLogRepository extends JdbcContactLogRepository {

        // static: @Repository 예외 변환 프록시(CGLIB)가 이 빈을 감싸, 인스턴스 필드를 켜면 프록시 쪽만 바뀌고 원본은 그대로였다 (PR #309 첫 실제 실행)
        static volatile boolean failMockSms;
        static volatile boolean failMarkConverted;

        FailingContactLogRepository(JdbcTemplate jdbc) {
            super(jdbc);
        }

        @Override
        public void insertMockSms(MockSmsRow r) {
            super.insertMockSms(!failMockSms ? r
                    : new MockSmsRow(r.groupId(), r.guardianId(), r.petId(), -1L, r.template(), r.body(),
                    r.contactedAt(), r.createdBy())); // fk_contact_schedule 위반
        }

        @Override
        public void markConverted(long contactLogId, long visitId) {
            super.markConverted(contactLogId, failMarkConverted ? -1L : visitId); // fk_contact_visit 위반
        }
    }

    /** 테스트가 바꿀 수 있는 시계. KstClock이 withZone으로 감싸도 같은 시각을 본다 */
    static final class MutableClock extends Clock {

        private final AtomicReference<Instant> now;
        private final ZoneId zone;

        MutableClock(AtomicReference<Instant> now, ZoneId zone) {
            this.now = now;
            this.zone = zone;
        }

        void set(LocalDateTime kst) {
            now.set(kst.atZone(KstClock.ZONE).toInstant());
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(now, zone);
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }
}
