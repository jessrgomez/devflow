package com.devflow.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Idempotency-Key: a change (POST, PUT, PATCH, DELETE under /api) sent with this header is applied
 * once, however often it is sent. Clients that retry after a lost connection, like the Android app
 * replaying changes made offline, send a new random key with each change and the same key with
 * each retry of it. Requests without the header work exactly as before.
 *
 * <ul>
 * <li>The first request with a key runs as usual; a successful (2xx) answer is kept for 30 days
 * (IdempotencyStore) and the same request sent again gets that answer, with
 * {@code Idempotent-Replayed: true}, without running again.</li>
 * <li>An error answer isn't kept: the key is freed, so a retry runs again (it may succeed once,
 * for example, the person is given the permission).</li>
 * <li>The same key with a different request (method, path or body) is refused: 422
 * {@code idempotency_key_reused}. For file uploads (multipart), whose bodies differ on every send,
 * only the method and path are compared.</li>
 * <li>While the first request is still running, a retry gets 409 {@code idempotency_in_progress}
 * with Retry-After.</li>
 * </ul>
 *
 * Keys belong to the signed-in user: another person's request with the same key is unrelated. Runs
 * after the security filters, so it only sees requests that passed sign-in and CSRF.
 */
@Component
public class IdempotencyFilter extends OncePerRequestFilter {

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private static final Logger log = LoggerFactory.getLogger(IdempotencyFilter.class);
    private static final Set<String> CHANGES = Set.of("POST", "PUT", "PATCH", "DELETE");
    /** Visible ASCII, no spaces: a UUID fits easily. */
    private static final Pattern VALID_KEY = Pattern.compile("[\\x21-\\x7E]{1,255}");
    /** Larger answers aren't kept (the request then isn't protected against retries). */
    static final int MAX_KEPT_ANSWER = 4 * 1024 * 1024;

    private final IdempotencyStore store;
    private final CurrentUser currentUser;
    private final TimeSource time;

    public IdempotencyFilter(IdempotencyStore store, CurrentUser currentUser, TimeSource time) {
        this.store = store;
        this.currentUser = currentUser;
        this.time = time;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return request.getHeader(HEADER) == null || !CHANGES.contains(request.getMethod())
                || !path.startsWith("/api/") || path.startsWith("/api/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!currentUser.isSignedIn()) {
            chain.doFilter(request, response); // webhooks (their own signatures), or the 401 to come
            return;
        }
        String key = request.getHeader(HEADER).trim();
        if (!VALID_KEY.matcher(key).matches()) {
            ProblemWriter.write(response, HttpStatus.BAD_REQUEST, ErrorCodes.INVALID_IDEMPOTENCY_KEY,
                    "Idempotency-Key must be 1 to 255 visible characters, without spaces. Use a new random UUID for each change.");
            return;
        }
        String userId = currentUser.id();

        HttpServletRequest forwarded = request;
        String contentType = request.getContentType();
        boolean upload = contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("multipart/");
        byte[] body = null;
        if (!upload) {
            body = request.getInputStream().readAllBytes();
            forwarded = new ReadBody(request, body);
        }
        String requestHash = hash(request, body);

        Instant now = time.now();
        if (!store.start(userId, key, requestHash, now)) {
            IdempotencyStore.Entry entry = store.find(userId, key).orElse(null);
            if (entry == null) { // freed meanwhile: claim it again
                if (!store.start(userId, key, requestHash, now)) {
                    stillRunning(response);
                    return;
                }
            } else if (!entry.requestHash().equals(requestHash)) {
                ProblemWriter.write(response, HttpStatus.valueOf(422), ErrorCodes.IDEMPOTENCY_KEY_REUSED,
                        "This Idempotency-Key was already used for a different change. Send a new key with each new change.");
                return;
            } else if (entry.done()) {
                replay(response, entry);
                return;
            } else if (!entry.createdAt().isBefore(now.minus(IdempotencyStore.ABANDONED_AFTER))
                    || !store.takeOver(userId, key, entry.createdAt(), now)) {
                stillRunning(response);
                return;
            }
        }

        ContentCachingResponseWrapper answer = new ContentCachingResponseWrapper(response);
        boolean kept = false;
        try {
            chain.doFilter(forwarded, answer);
            kept = keep(userId, key, answer);
        } finally {
            try {
                if (!kept) {
                    store.forget(userId, key);
                }
            } catch (RuntimeException ex) {
                log.warn("Couldn't free Idempotency-Key {} of {}: {}", key, userId, ex.getMessage());
            } finally {
                answer.copyBodyToResponse();
            }
        }
    }

    private boolean keep(String userId, String key, ContentCachingResponseWrapper answer) {
        int status = answer.getStatus();
        byte[] body = answer.getContentAsByteArray();
        if (status < 200 || status >= 300 || body.length > MAX_KEPT_ANSWER) {
            return false;
        }
        try {
            store.finish(userId, key, status, answer.getContentType(), body);
            return true;
        } catch (RuntimeException ex) {
            log.warn("Couldn't keep the answer for Idempotency-Key {} of {}: {}", key, userId, ex.getMessage());
            return false;
        }
    }

    private static void replay(HttpServletResponse response, IdempotencyStore.Entry entry) throws IOException {
        response.setStatus(entry.status());
        response.setHeader(REPLAYED_HEADER, "true");
        if (entry.contentType() != null) {
            response.setContentType(entry.contentType());
        }
        byte[] body = entry.body() == null ? new byte[0] : entry.body();
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
    }

    private static void stillRunning(HttpServletResponse response) throws IOException {
        response.setHeader("Retry-After", "2");
        ProblemWriter.write(response, HttpStatus.CONFLICT, ErrorCodes.IDEMPOTENCY_IN_PROGRESS,
                "This change is still being saved. Wait a moment, then send it again.");
    }

    /** The method, the path with its query, and the body (left out for uploads). */
    private static String hash(HttpServletRequest request, byte[] body) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String query = request.getQueryString();
            digest.update((request.getMethod() + " " + request.getRequestURI() + (query == null ? "" : "?" + query)
                    + "\n").getBytes(StandardCharsets.UTF_8));
            digest.update(body == null ? "multipart".getBytes(StandardCharsets.UTF_8) : body);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** The request with its body already read (to compare it), read again by the controller. */
    private static final class ReadBody extends HttpServletRequestWrapper {

        private final byte[] body;

        ReadBody(HttpServletRequest request, byte[] body) {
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
                public int read(byte[] buffer, int offset, int length) {
                    return in.read(buffer, offset, length);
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
            String encoding = getCharacterEncoding();
            Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }
}
