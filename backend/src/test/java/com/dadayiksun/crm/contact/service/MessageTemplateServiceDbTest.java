package com.dadayiksun.crm.contact.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.dadayiksun.crm.common.audit.SessionKeys;
import com.dadayiksun.crm.contact.dto.MessageTemplateItem;
import com.dadayiksun.crm.support.RealDbTest;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * B-04 문자 문구 저장의 잠금 읽기를 실제 MySQL로 본다 (FR-ADM-006 · FR-ADM-008, #180, #325).
 * 다른 트랜잭션이 문구 행을 바꾸는 중이면 저장은 그 커밋을 기다렸다가 최신 문구를 '이전 값'으로 이력에 남긴다.
 * 잠그지 않고 읽으면 커밋 전 값(스냅샷)을 이전 값으로 남겨 이력과 실제 값이 어긋난다.
 *
 * <p>message_template은 행이 두 개뿐인 공유 행이라 테스트가 끝나면 원래 문구로 되돌린다 (다른 DB 테스트가 미용 문구를 쓴다).
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class MessageTemplateServiceDbTest extends RealDbTest {

    private static final String CODE = "GROOMING";

    @Autowired
    private MessageTemplateService service;
    @Autowired
    private ObjectMapper json;

    private String originalBody;
    private long staffId;

    @BeforeEach
    void setUp() {
        originalBody = jdbc.queryForObject("SELECT body FROM message_template WHERE template_code = ?", String.class,
                CODE);
        staffId = staff("관리자가");
    }

    @AfterEach
    void restore() {
        jdbc.update("UPDATE message_template SET body = ? WHERE template_code = ?", originalBody, CODE);
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void 다른_트랜잭션이_문구를_바꾸는_중이면_커밋을_기다렸다가_그_값을_이전_값으로_남긴다() throws Exception {
        String other = "{아이 이름} 미용 예정일은 {예정일}입니다. (다른 관리자)";
        String mine = "{아이 이름} 미용 예정일은 {예정일}입니다. (이번 저장)";
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (PreparedStatement ps = holder.prepareStatement(
                    "UPDATE message_template SET body = ? WHERE template_code = ?")) {
                ps.setString(1, other);
                ps.setString(2, CODE);
                ps.executeUpdate(); // 행 잠금을 쥐고 아직 커밋하지 않음
            }

            Future<MessageTemplateItem> saving = pool.submit(() -> {
                loginAs(staffId);
                try {
                    return service.save(new MessageTemplateItem.SaveRequest(CODE, mine));
                } finally {
                    RequestContextHolder.resetRequestAttributes();
                }
            });

            // 잠금 읽기라 다른 트랜잭션의 커밋 전에는 끝나지 않는다
            assertThat(waitsFor(saving, 700)).isTrue();

            holder.commit();
            holder.setAutoCommit(true);
            assertThat(saving.get(20, TimeUnit.SECONDS).body()).isEqualTo(mine);
        } finally {
            pool.shutdownNow();
        }

        Map<String, Object> log = jdbc.queryForMap("""
                SELECT before_json, after_json FROM change_log
                 WHERE target_type = 'MESSAGE_TEMPLATE' AND target_id = ? AND created_by = ?
                 ORDER BY change_log_id DESC LIMIT 1
                """, CODE, staffId);
        assertThat(json.readTree(log.get("before_json").toString()).get("body").asText()).isEqualTo(other);
        assertThat(json.readTree(log.get("after_json").toString()).get("body").asText()).isEqualTo(mine);
        assertThat(jdbc.queryForObject("SELECT body FROM message_template WHERE template_code = ?", String.class, CODE))
                .isEqualTo(mine);
    }

    @Test
    void 같은_문구를_다시_저장하면_이력을_남기지_않는다() {
        loginAs(staffId);
        String body = "{아이 이름} 미용 예정일은 {예정일}입니다. (같은 값)";

        service.save(new MessageTemplateItem.SaveRequest(CODE, body));
        service.save(new MessageTemplateItem.SaveRequest(CODE, body));

        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM change_log WHERE target_type = 'MESSAGE_TEMPLATE' AND target_id = ? AND created_by = ?
                """, Integer.class, CODE, staffId)).isEqualTo(1);
    }

    /** 바꾼 직원은 세션에서 읽는다 (CurrentStaffAuditor) */
    private static void loginAs(long staffId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionKeys.STAFF_ID, staffId);
        request.setSession(session);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    /** 그 시간 안에 끝나지 않으면 true (잠금을 기다리는 중) */
    private static boolean waitsFor(Future<?> future, long millis) throws Exception {
        try {
            future.get(millis, TimeUnit.MILLISECONDS);
            return false;
        } catch (TimeoutException e) {
            return true;
        }
    }
}
