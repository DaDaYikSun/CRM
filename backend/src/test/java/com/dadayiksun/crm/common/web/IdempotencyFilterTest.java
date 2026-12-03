package com.dadayiksun.crm.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

import jakarta.servlet.FilterChain;

/** 같은 저장 요청을 두 번 보내면 한 번만 처리한다 (K15, POL-ERR-002). */
class IdempotencyFilterTest {

    private IdempotencyFilter filter;
    private AtomicInteger handled;
    private FilterChain chain;
    private MockHttpSession session;

    @BeforeEach
    void setUp() {
        filter = new IdempotencyFilter(new IdempotencyStore(Clock.systemUTC()));
        handled = new AtomicInteger();
        session = new MockHttpSession();
        chain = (req, res) -> {
            int n = handled.incrementAndGet();
            res.setContentType("application/json");
            res.getOutputStream().write(("{\"data\":{\"visitId\":" + n + "}}").getBytes(StandardCharsets.UTF_8));
        };
    }

    private MockHttpServletResponse send(String method, String uri, String key) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setSession(session);
        if (key != null) {
            request.addHeader(IdempotencyFilter.HEADER, key);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    private MockHttpServletResponse sendJson(String key, String body) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/contacts");
        request.setSession(session);
        request.addHeader(IdempotencyFilter.HEADER, key);
        request.setContentType("application/json");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    @Test
    void 같은_키_같은_본문이면_처음_응답을_돌려준다() throws Exception {
        MockHttpServletResponse first = sendJson("key-j", "{\"memo\":\"a\"}");
        MockHttpServletResponse second = sendJson("key-j", "{\"memo\":\"a\"}");

        assertThat(handled.get()).isEqualTo(1);
        assertThat(second.getContentAsString()).isEqualTo(first.getContentAsString());
    }

    @Test
    void 같은_키에_다른_본문이면_처리하지_않고_409() throws Exception {
        // 응답을 잃은 뒤 입력을 고쳐 다시 저장: 처음 저장은 이미 끝났다 (#475)
        sendJson("key-j", "{\"memo\":\"a\"}");
        MockHttpServletResponse second = sendJson("key-j", "{\"memo\":\"b\"}");

        assertThat(handled.get()).isEqualTo(1);
        assertThat(second.getStatus()).isEqualTo(409);
        assertThat(second.getContentAsString()).contains("IDEMPOTENCY_BODY_CHANGED");
    }

    @Test
    void multipart의_boundary에_json이_들어_있어도_JSON으로_보지_않는다() {
        MockHttpServletRequest upload = new MockHttpServletRequest("POST", "/api/pets/1/photo");
        upload.setContentType("multipart/form-data; boundary=json-boundary");
        assertThat(IdempotencyFilter.isJson(upload)).isFalse();
        MockHttpServletRequest json = new MockHttpServletRequest("POST", "/api/contacts");
        json.setContentType("application/json;charset=UTF-8");
        assertThat(IdempotencyFilter.isJson(json)).isTrue();
        json.setContentType("application/merge-patch+json");
        assertThat(IdempotencyFilter.isJson(json)).isTrue();
        json.setContentType("application"); // 하위 유형이 없으면 예외 대신 JSON 아님
        assertThat(IdempotencyFilter.isJson(json)).isFalse();
    }

    @Test
    void 처리하는_쪽은_읽은_본문을_그대로_받는다() throws Exception {
        chain = (req, res) -> {
            handled.incrementAndGet();
            res.getOutputStream().write(req.getInputStream().readAllBytes());
        };
        MockHttpServletResponse res = sendJson("key-r", "{\"memo\":\"그대로\"}");

        assertThat(res.getContentAsString(StandardCharsets.UTF_8)).isEqualTo("{\"memo\":\"그대로\"}");
    }

    @Test
    void 같은_키로_두_번_보내면_한_번만_처리하고_같은_응답() throws Exception {
        MockHttpServletResponse first = send("POST", "/api/pets/1/visits", "key-1");
        MockHttpServletResponse second = send("POST", "/api/pets/1/visits", "key-1");

        assertThat(handled.get()).isEqualTo(1);
        assertThat(second.getContentAsString()).isEqualTo(first.getContentAsString());
        assertThat(second.getStatus()).isEqualTo(first.getStatus());
    }

    @Test
    void 비밀값_응답은_기억하지_않아_같은_키로_다시_오면_새로_처리한다() throws Exception {
        // 임시 비밀번호 응답처럼 Controller가 DO_NOT_REMEMBER를 켜면 메모리에 남기지 않는다 (#331, K25)
        chain = (req, res) -> {
            req.setAttribute(IdempotencyFilter.DO_NOT_REMEMBER, true);
            handled.incrementAndGet();
            res.getOutputStream().write("{\"data\":{\"tempPassword\":\"x\"}}".getBytes(StandardCharsets.UTF_8));
        };
        send("POST", "/api/admin/staff/7/reset-password", "key-secret");
        send("POST", "/api/admin/staff/7/reset-password", "key-secret");

        assertThat(handled.get()).isEqualTo(2);
    }

    @Test
    void 키가_다르면_각각_처리() throws Exception {
        send("POST", "/api/pets/1/visits", "key-1");
        send("POST", "/api/pets/1/visits", "key-2");
        assertThat(handled.get()).isEqualTo(2);
    }

    @Test
    void 키가_없거나_조회면_그대로_처리() throws Exception {
        send("POST", "/api/pets/1/visits", null);
        send("POST", "/api/pets/1/visits", null);
        send("GET", "/api/pets/1", "key-1");
        send("GET", "/api/pets/1", "key-1");
        assertThat(handled.get()).isEqualTo(4);
    }

    @Test
    void 서버_오류는_기억하지_않아_다시_저장할_수_있다() throws Exception {
        FilterChain failing = (req, res) -> {
            handled.incrementAndGet();
            ((jakarta.servlet.http.HttpServletResponse) res).setStatus(500);
        };
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/contacts");
        request.setSession(session);
        request.addHeader(IdempotencyFilter.HEADER, "key-9");
        filter.doFilter(request, new MockHttpServletResponse(), failing);

        send("POST", "/api/contacts", "key-9");
        assertThat(handled.get()).isEqualTo(2);
    }

    @Test
    void 입력_오류_4xx는_기억하지_않아_고쳐서_같은_키로_다시_보내면_처리한다() throws Exception {
        FilterChain invalid = (req, res) -> {
            handled.incrementAndGet();
            ((jakarta.servlet.http.HttpServletResponse) res).setStatus(400);
        };
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/guardians");
        request.setSession(session);
        request.addHeader(IdempotencyFilter.HEADER, "key-4");
        filter.doFilter(request, new MockHttpServletResponse(), invalid);

        MockHttpServletResponse fixed = send("POST", "/api/guardians", "key-4");
        assertThat(handled.get()).isEqualTo(2);
        assertThat(fixed.getStatus()).isEqualTo(200);
    }

    @Test
    void 처음_요청이_끝나지_않으면_두_번째_요청은_저장하지_않고_저장_실패로_답한다() throws Exception {
        IdempotencyStore store = new IdempotencyStore(Clock.systemUTC());
        filter = new IdempotencyFilter(store, Duration.ofMillis(50));
        // 처음 요청이 처리 중인 상태 (끝나지 않음)
        store.claim(session.getId() + "|POST|/api/pets/1/visits|key-slow");

        MockHttpServletResponse second = send("POST", "/api/pets/1/visits", "key-slow");

        assertThat(handled.get()).isZero();
        assertThat(second.getStatus()).isEqualTo(500);
        assertThat(second.getContentAsString(StandardCharsets.UTF_8))
                .contains("\"code\":\"INTERNAL_ERROR\"").contains("저장하지 못했습니다. 다시 시도해 주세요.");
    }
}
