package com.dadayiksun.crm.common.web;

import java.io.IOException;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 요청 추적 ID와 요청 한 줄 로그 (#641, 운영 · 관측).
 *
 * <p>요청마다 ID를 새로 만들어 로그 형식의 {@code %X{requestId}}로 그 요청이 남기는 모든 로그 줄에 붙이고,
 * 응답 헤더 {@value #HEADER}로 돌려준다. 오류가 났을 때 헤더의 ID로 서버 로그에서 그 요청을 찾는다.
 * 요청이 끝나면 {@code 메서드 · 주소 · 상태 코드 · 걸린 시간(ms)} 한 줄을 남긴다.
 *
 * <p>ID는 서버가 항상 새로 만든다. 요청이 보낸 값은 받지 않는다 (로그에 엉뚱한 글자를 끼워 넣는 것을 막는다).
 * 개인정보를 남기지 않는다 (CLAUDE.md 8번): 요청 본문 · 쿼리 값(검색어 · 전화번호 등) · 쿠키 · 사용자 정보는 찍지 않고
 * 메서드와 주소 모양만 남긴다. 경로 값(전화번호 · 이름이 들어갈 수 있다)은 찍지 않는다: 컨트롤러에 닿은 요청은 경로 틀
 * ({@code /api/pets/{id}})을, 닿기 전에 막힌 요청(401 · 404 등)은 앞 두 마디까지만 남긴다 (PR #642 CodeRabbit 리뷰).
 * 응답 본문과 오류 응답 모양은 바꾸지 않는다 (API 설계 1-2).
 *
 * <p>가장 바깥에서 돈다: 보안 필터 · 저장 두 번 막기 필터가 막은 요청(403 · 409)도 같은 ID와 한 줄 로그를 남긴다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestTraceFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    /** 로그 형식 {@code %X{requestId}}가 읽는 이름 (application.yml) */
    public static final String MDC_KEY = "requestId";

    private static final Logger log = LoggerFactory.getLogger(RequestTraceFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = UUID.randomUUID().toString().substring(0, 8);
        MDC.put(MDC_KEY, requestId);
        response.setHeader(HEADER, requestId);
        long startedAt = System.nanoTime();
        int failedStatus = 0;
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException e) {
            // 오류 응답을 만드는 곳(GlobalExceptionHandler)까지 못 간 오류: 서버 오류로 센다
            failedStatus = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
            // ID가 아직 로그 형식에 붙어 있을 때 남긴다. 아래 finally가 ID를 지운 뒤에는 같은 ID로 찾을 수 없다
            log.error("요청 처리 중 필터 밖으로 예외가 전파됨", e);
            throw e;
        } finally {
            int status = failedStatus != 0 ? failedStatus : response.getStatus();
            long tookMs = (System.nanoTime() - startedAt) / 1_000_000;
            if (status >= 500) {
                log.warn("{} {} -> {} ({}ms)", request.getMethod(), tracePath(request), status, tookMs);
            } else {
                log.info("{} {} -> {} ({}ms)", request.getMethod(), tracePath(request), status, tookMs);
            }
            MDC.remove(MDC_KEY);
        }
    }

    /**
     * 로그에 남길 주소 모양. 컨트롤러가 정해진 요청은 경로 틀, 아니면(보안 필터가 먼저 막은 요청 · 없는 주소) 앞 두 마디까지만 남기고
     * 나머지는 {@code /**}로 가린다. 경로 값을 그대로 남기면 {@code /api/guardians/010-0000-0000} 같은 요청이 전화번호를 로그에 남긴다.
     */
    static String tracePath(HttpServletRequest request) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (pattern instanceof String matched) {
            return matched;
        }
        String[] segments = request.getRequestURI().split("/");
        // 맨 앞은 빈 칸이라 segments[1], segments[2]가 앞 두 마디
        if (segments.length <= 3) {
            return request.getRequestURI();
        }
        return "/" + segments[1] + "/" + segments[2] + "/**";
    }
}
