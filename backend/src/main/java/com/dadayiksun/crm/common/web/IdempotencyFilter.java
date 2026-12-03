package com.dadayiksun.crm.common.web;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Set;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * 저장 두 번 막기 (팀 결정 K15, POL-ERR-002, API 설계 1-5).
 *
 * <p>화면은 저장 폼 하나에 키 하나를 만들어 {@value #HEADER} 헤더에 싣고, 저장이 성공할 때까지 같은 키를 쓴다
 * ({@code frontend/README.md}, {@code newIdempotencyKey()}). 버튼을 두 번 누르거나 응답이 늦어 같은 요청이 다시 오면,
 * 서버는 처음 요청만 처리하고 두 번째 요청에는 처음 응답을 그대로 돌려준다.
 * 처음 요청이 아직 처리 중이면 끝날 때까지 기다렸다가 같은 응답을 준다. 기다려도 끝나지 않으면 저장하지 않고
 * 저장 실패(500 INTERNAL_ERROR, 정책 4-2 문구)로 답한다. 같은 키로 다시 보내면 그때는 처음 응답을 받는다 [제안].
 *
 * <p>같은 요청의 기준: 같은 세션 + 같은 메서드 · 주소 + 같은 키. 키는 {@link IdempotencyStore#TTL} 동안 기억한다.
 * 오류 응답(4xx · 5xx)은 기억하지 않는다. 4xx는 저장이 일어나지 않았으니, 입력을 고쳐 같은 키로 다시 보내면 새로 처리한다.
 * 5xx는 다시 저장할 수 있게. 헤더가 없는 요청은 그대로 처리한다.
 *
 * <p>같은 키에 <b>다른 본문</b>이 오면(응답을 잃은 뒤 입력을 고쳐 다시 저장) 처음 응답을 돌려주지 않고
 * 409 {@code IDEMPOTENCY_BODY_CHANGED}로 답한다. 처음 저장은 이미 끝났으니 화면이 새로 불러와 보여 준다.
 * 키를 본문마다 새로 만들면 같은 연락이 두 번 저장되고, 처음 응답을 돌려주면 고친 내용이 빠진 채 성공으로 보여서다
 * (#475, PR #459 · #465 · #466 CodeRabbit 리뷰). 지문은 JSON 본문만 잡는다: 사진 같은 큰 본문은 메모리에 다 읽지 않는다.
 *
 * <p>응답에 비밀값(임시 비밀번호 등)이 있으면 Controller가 요청 속성 {@link #DO_NOT_REMEMBER}를 켠다.
 * 그 응답은 기억하지 않는다: 같은 키로 다시 오면 새로 처리한다 (#331, 팀 결정 K25)
 */
@Component
public class IdempotencyFilter extends OncePerRequestFilter {

    public static final String HEADER = "Idempotency-Key";
    /** 이 요청 속성이 true면 응답을 기억하지 않는다 (비밀값이 담긴 응답, #331 · K25) */
    public static final String DO_NOT_REMEMBER = IdempotencyFilter.class.getName() + ".DO_NOT_REMEMBER";
    private static final Set<String> SAVE_METHODS = Set.of("POST", "PUT", "PATCH");
    private static final Duration WAIT = Duration.ofSeconds(10);
    /** 오류 본문만 쓰는 용도 (날짜 칸 없음). 형식은 공통 {@link ErrorResponse}, 문구는 {@link ErrorCode} 한 곳 (K16 ②). */
    private static final ObjectMapper JSON = new ObjectMapper();

    private final IdempotencyStore store;
    private final Duration wait;

    public IdempotencyFilter() {
        this(new IdempotencyStore(Clock.systemUTC()));
    }

    public IdempotencyFilter(IdempotencyStore store) {
        this(store, WAIT);
    }

    IdempotencyFilter(IdempotencyStore store, Duration wait) {
        this.store = store;
        this.wait = wait;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String key = request.getHeader(HEADER);
        return !SAVE_METHODS.contains(request.getMethod()) || key == null || key.isBlank();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String storeKey = scope(request) + "|" + request.getMethod() + "|" + request.getRequestURI()
                + "|" + request.getHeader(HEADER).trim();
        String fingerprint = null;
        if (isJson(request) && fitsFingerprint(request)) {
            byte[] body = request.getInputStream().readAllBytes();
            fingerprint = sha256(body);
            request = new CachedBody(request, body);
        }

        IdempotencyStore.Claim claim = store.claim(storeKey);
        if (!claim.first()) {
            IdempotencyStore.StoredResponse earlier = claim.await(wait);
            if (earlier != null) {
                replayOrReject(earlier, fingerprint, response);
                return;
            }
            // 처음 요청이 서버 오류로 끝났거나 너무 오래 걸림: 이 요청을 새로 처리한다
            claim = store.claim(storeKey);
            if (!claim.first()) {
                IdempotencyStore.StoredResponse again = claim.await(wait);
                if (again != null) {
                    replayOrReject(again, fingerprint, response);
                } else {
                    // 처음 요청이 아직 처리 중: 이 요청까지 저장하면 같은 기록이 두 번 생긴다 (K15)
                    inProgress(response);
                }
                return;
            }
        }

        ContentCachingResponseWrapper wrapper = new ContentCachingResponseWrapper(response);
        boolean stored = false;
        try {
            chain.doFilter(request, wrapper);
            if (wrapper.getStatus() < 400 && !Boolean.TRUE.equals(request.getAttribute(DO_NOT_REMEMBER))) {
                store.complete(storeKey, new IdempotencyStore.StoredResponse(
                        wrapper.getStatus(), wrapper.getContentType(), wrapper.getContentAsByteArray(), fingerprint));
                stored = true;
            }
        } finally {
            if (!stored) {
                store.release(storeKey);
            }
            wrapper.copyBodyToResponse();
        }
    }

    private static String scope(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        return session != null ? session.getId() : "no-session";
    }

    private static void replayOrReject(IdempotencyStore.StoredResponse stored, String fingerprint,
            HttpServletResponse response) throws IOException {
        if (stored.fingerprint() != null && fingerprint != null && !stored.fingerprint().equals(fingerprint)) {
            writeError(response, ErrorCode.IDEMPOTENCY_BODY_CHANGED, ErrorCode.IDEMPOTENCY_BODY_CHANGED.message());
            return;
        }
        replay(stored, response);
    }

    /** 미디어 유형이 application/json 또는 +json일 때만 (multipart의 boundary 값에 json이 들어 있어도 아님, PR #476 리뷰) */
    static boolean isJson(HttpServletRequest request) {
        String type = request.getContentType();
        if (type == null) {
            return false;
        }
        try {
            MediaType media = MediaType.parseMediaType(type);
            return "application".equals(media.getType())
                    && ("json".equals(media.getSubtype()) || media.getSubtype().endsWith("+json"));
        } catch (org.springframework.util.InvalidMimeTypeException | org.springframework.http.InvalidMediaTypeException e) {
            // 'application'처럼 하위 유형이 없는 값: JSON이 아니라고 보고 지금처럼 처리한다 (PR #476 리뷰)
            return false;
        }
    }

    /**
     * 지문을 낼 본문 크기 상한. 길이를 모르거나 이보다 크면 본문을 메모리에 미리 읽지 않고 지문 없이 지금처럼 처리한다
     * (처음 응답을 돌려주는 동작은 같다, PR #476 리뷰). 저장 폼 JSON은 몇 KB라 넉넉하다.
     * shortcut: 큰 JSON을 거절하는 상한은 정하지 않았다. 필요하면 서버 설정(요청 크기)이나 배포 프록시에서 정한다
     */
    static final long FINGERPRINT_MAX_BYTES = 1024 * 1024;

    private static boolean fitsFingerprint(HttpServletRequest request) {
        long length = request.getContentLengthLong();
        return length >= 0 && length <= FINGERPRINT_MAX_BYTES;
    }

    private static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // 모든 JVM에 있다
        }
    }

    private static void writeError(HttpServletResponse response, ErrorCode code, String message) throws IOException {
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        JSON.writeValue(response.getOutputStream(), ErrorResponse.of(code.name(), message));
        response.flushBuffer();
    }

    /** 지문을 내려고 먼저 읽은 본문을 Controller가 다시 읽을 수 있게 돌려준다 */
    private static final class CachedBody extends HttpServletRequestWrapper {
        private final byte[] body;

        CachedBody(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return in.read();
                }

                @Override
                public int read(byte[] b, int off, int len) {
                    return in.read(b, off, len);
                }

                @Override
                public boolean isFinished() {
                    return in.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException();
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            String enc = getCharacterEncoding() != null ? getCharacterEncoding() : StandardCharsets.UTF_8.name();
            return new BufferedReader(new InputStreamReader(getInputStream(), java.nio.charset.Charset.forName(enc)));
        }
    }

    private static void inProgress(HttpServletResponse response) throws IOException {
        // 처음 요청이 끝나지 않아 처리하지 않은 두 번째 요청: C1 형식, 정책 4-2 '저장 실패'
        ErrorCode code = ErrorCode.INTERNAL_ERROR;
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        JSON.writeValue(response.getOutputStream(), ErrorResponse.of(code.name(), ErrorCode.internalErrorMessage(false)));
        response.flushBuffer();
    }

    private static void replay(IdempotencyStore.StoredResponse stored, HttpServletResponse response) throws IOException {
        response.setStatus(stored.status());
        if (stored.contentType() != null) {
            response.setContentType(stored.contentType());
        }
        response.getOutputStream().write(stored.body());
        response.flushBuffer();
    }
}
