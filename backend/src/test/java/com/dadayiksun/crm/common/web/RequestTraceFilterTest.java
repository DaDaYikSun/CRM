package com.dadayiksun.crm.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.common.error.GlobalExceptionHandler;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.ServletException;

/** 요청 추적 ID와 요청 한 줄 로그 (#641). 개인정보를 남기지 않는다 (CLAUDE.md 8번). */
class RequestTraceFilterTest {

    @RestController
    static class ProbeController {
        @GetMapping("/probe/ok")
        String ok() {
            return "ok";
        }

        @GetMapping("/probe/pets/{id}")
        String pet(@org.springframework.web.bind.annotation.PathVariable String id) {
            return id;
        }

        @GetMapping("/probe/boom")
        String boom() {
            throw new IllegalStateException("의도한 오류");
        }

        @GetMapping("/probe/guardians/{phone}/boom")
        String guardianBoom(@org.springframework.web.bind.annotation.PathVariable String phone) {
            throw new IllegalStateException("의도한 오류");
        }
    }

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger traceLogger = (Logger) LoggerFactory.getLogger(RequestTraceFilter.class);
    private final Logger errorLogger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        logs.start();
        traceLogger.addAppender(logs);
        errorLogger.addAppender(logs);
        mvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new RequestTraceFilter())
                .build();
    }

    @AfterEach
    void tearDown() {
        traceLogger.detachAppender(logs);
        errorLogger.detachAppender(logs);
        logs.stop();
        MDC.clear();
    }

    private List<ILoggingEvent> events() {
        return List.copyOf(logs.list);
    }

    @Test
    void 응답_헤더에_요청마다_다른_ID를_준다() throws Exception {
        String first = mvc.perform(get("/probe/ok")).andReturn().getResponse().getHeader(RequestTraceFilter.HEADER);
        String second = mvc.perform(get("/probe/ok")).andReturn().getResponse().getHeader(RequestTraceFilter.HEADER);

        assertThat(first).hasSize(8).isNotEqualTo(second);
    }

    @Test
    void 요청이_보낸_ID는_받지_않는다() throws Exception {
        String sent = "evil\nINJECTED";
        String id = mvc.perform(get("/probe/ok").header(RequestTraceFilter.HEADER, sent))
                .andReturn().getResponse().getHeader(RequestTraceFilter.HEADER);

        assertThat(id).isNotEqualTo(sent).doesNotContain("\n");
    }

    @Test
    void 요청_한_줄_로그는_메서드_주소_상태_시간만_남기고_쿼리_값은_남기지_않는다() throws Exception {
        mvc.perform(get("/probe/ok").param("phone", "010-0000-0000").param("q", "보호자이름"))
                .andExpect(status().isOk());

        assertThat(events()).hasSize(1);
        ILoggingEvent line = events().get(0);
        assertThat(line.getLevel()).isEqualTo(Level.INFO);
        assertThat(line.getFormattedMessage()).matches("GET /probe/ok -> 200 \\(\\d+ms\\)");
        assertThat(line.getFormattedMessage()).doesNotContain("010-0000-0000").doesNotContain("보호자이름");
    }

    @Test
    void 경로_값은_로그에_남기지_않고_컨트롤러가_정해진_요청은_경로_틀을_남긴다() throws Exception {
        mvc.perform(get("/probe/pets/12345")).andExpect(status().isOk());

        assertThat(events()).hasSize(1);
        assertThat(events().get(0).getFormattedMessage()).startsWith("GET /probe/pets/{id} -> 200 (").endsWith("ms)");
        assertThat(events().get(0).getFormattedMessage()).doesNotContain("12345");
    }

    @Test
    void 컨트롤러에_닿기_전에_막힌_요청은_앞_두_마디만_남겨_전화번호를_가린다() throws Exception {
        mvc.perform(get("/probe/guardians/010-0000-0000")).andExpect(status().isNotFound());

        assertThat(events()).hasSize(1);
        assertThat(events().get(0).getFormattedMessage()).startsWith("GET /probe/guardians/** -> 404 (").endsWith("ms)");
        assertThat(events().get(0).getFormattedMessage()).doesNotContain("010-0000-0000");
    }

    @Test
    void 서버_오류는_오류_로그와_요청_로그가_헤더의_ID로_묶인다() throws Exception {
        MockHttpServletResponse response = mvc.perform(get("/probe/boom")).andExpect(status().isInternalServerError())
                .andReturn().getResponse();
        String id = response.getHeader(RequestTraceFilter.HEADER);

        assertThat(events()).hasSize(2);
        assertThat(events()).allSatisfy(e -> assertThat(e.getMDCPropertyMap()).containsEntry("requestId", id));
        assertThat(events().get(0).getLevel()).isEqualTo(Level.ERROR);
        assertThat(events().get(1).getLevel()).isEqualTo(Level.WARN);
        assertThat(events().get(1).getFormattedMessage()).matches("GET /probe/boom -> 500 \\(\\d+ms\\)");
    }

    @Test
    void 서버_오류_로그에도_경로_값을_남기지_않고_같은_ID로_묶인다() throws Exception {
        MockHttpServletResponse response = mvc.perform(get("/probe/guardians/010-0000-0000/boom"))
                .andExpect(status().isInternalServerError()).andReturn().getResponse();
        String id = response.getHeader(RequestTraceFilter.HEADER);

        // 오류 로그(GlobalExceptionHandler)와 요청 한 줄 로그 둘 다에 전화번호가 없어야 한다 (#687, CLAUDE.md 8번)
        assertThat(events()).hasSize(2);
        assertThat(events().get(0).getLevel()).isEqualTo(Level.ERROR);
        assertThat(events()).allSatisfy(e -> {
            assertThat(e.getFormattedMessage()).doesNotContain("010-0000-0000");
            assertThat(e.getMDCPropertyMap()).containsEntry("requestId", id);
        });
    }

    @Test
    void 요청이_끝나면_ID를_비운다() throws Exception {
        mvc.perform(get("/probe/ok"));
        assertThat(MDC.get(RequestTraceFilter.MDC_KEY)).isNull();

        mvc.perform(get("/probe/boom"));
        assertThat(MDC.get(RequestTraceFilter.MDC_KEY)).isNull();
    }

    @Test
    void 오류_응답을_만드는_곳까지_못_간_오류도_500으로_남기고_ID를_비운다() {
        RequestTraceFilter filter = new RequestTraceFilter();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/probe/crash");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain crashing = new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res)
                    throws java.io.IOException, ServletException {
                throw new ServletException("필터 바깥 오류");
            }
        };

        assertThatThrownBy(() -> filter.doFilter(request, response, crashing)).isInstanceOf(ServletException.class);

        // 오류 로그는 ID가 붙어 있을 때 남기고, 그 뒤 요청 한 줄 로그가 같은 ID로 이어진다 (PR #642 CodeRabbit 리뷰)
        assertThat(events()).hasSize(2);
        assertThat(events().get(0).getLevel()).isEqualTo(Level.ERROR);
        String id = response.getHeader(RequestTraceFilter.HEADER);
        assertThat(events()).allSatisfy(e -> assertThat(e.getMDCPropertyMap()).containsEntry("requestId", id));
        assertThat(events().get(1).getFormattedMessage()).matches("GET /probe/crash -> 500 \\(\\d+ms\\)");
        assertThat(MDC.get(RequestTraceFilter.MDC_KEY)).isNull();
    }
}
