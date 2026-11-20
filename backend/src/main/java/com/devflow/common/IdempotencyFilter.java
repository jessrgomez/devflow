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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Idempotency-Key: a change (POST, PUT, PATCH, DELETE under /api) sent with this header is applied
 * once, however often it is sent. Clients that retry after a lost connection, like the Android app
 * replaying changes made offline, send a new random key with each change and the same key with
 * each retry of it. Requests without the header work exactly as before (no extra transaction).
 *
 * <ul>
 * <li>The first request with a key runs as usual; a successful (2xx) answer is kept for 30 days
 * (IdempotencyStore) and the same request sent again gets that answer, with
 * {@code Idempotent-Replayed: true}, without running again.</li>
 * <li>The key, the change and the kept answer are saved in one transaction (the services'
 * transactions join it): all of them or none. A server that stops halfway leaves nothing behind,
 * so the retry simply runs again. Live updates still go out only once it has committed.</li>
 * <li>An error answer isn't kept: the change is undone and the key stays free, so a retry runs
 * again (it may succeed once, for example, the person is given the permission). A successful answer
 * that can't be kept is undone too, and the client gets an error instead (500, or 409 when the
 * database refused the change): it never gets a success that wasn't saved.</li>
 * <li>The same key with a different request (method, path, If-Match or body) is refused: 422
 * {@code idempotency_key_reused}. For file uploads (multipart), whose bodies differ on every send,
 * the body isn't compared; they are received before the transaction starts.</li>
 * <li>A retry sent while the first request is still running waits for it, then gets its answer
 * (or runs, if the first one failed). After about 5 seconds (IdempotencyStore.CLAIM_LOCK_WAIT_SECONDS)
 * it gets 409 {@code idempotency_in_progress} with Retry-After instead.</li>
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
    /** Larger answers aren't kept (the change is then undone and answered with a 500). */
    static final int MAX_KEPT_ANSWER = 4 * 1024 * 1024;

    private final IdempotencyStore store;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final TransactionTemplate transactions;

    public IdempotencyFilter(IdempotencyStore store, CurrentUser currentUser, TimeSource time,
            PlatformTransactionManager transactionManager) {
        this.store = store;
        this.currentUser = currentUser;
        this.time = time;
        this.transactions = new TransactionTemplate(transactionManager); // PROPAGATION_REQUIRED: services join it
    }

    /** How a request with a key ended. Only KEPT commits. */
    private enum Outcome {
        /** It ran and succeeded: the change and its answer are saved. */
        KEPT,
        /** It ran and failed: the change is undone and the error goes out. */
        ERROR,
        /** Already done with this key: the kept answer goes out again. */
        REPLAY,
        /** The key was used for another request. */
        REUSED,
        /** The first request with this key is still running. */
        BUSY,
        /** It succeeded but its answer couldn't be kept, so the change is undone. */
        NOT_SAVED
    }

    /** The outcome, with the kept entry (REPLAY) or the reason (NOT_SAVED) when there is one. */
    private record Result(Outcome outcome, IdempotencyStore.Entry entry, RuntimeException error) {

        static Result of(Outcome outcome) {
            return new Result(outcome, null, null);
        }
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
        } else {
            receiveParts(request);
        }
        String requestHash = hash(request, body);

        HttpServletRequest toRun = forwarded;
        ContentCachingResponseWrapper answer = new ContentCachingResponseWrapper(response);
        AtomicBoolean ran = new AtomicBoolean();
        Result result;
        try {
            result = transactions.execute(tx -> {
                Result claimed = claim(userId, key, requestHash);
                if (claimed != null) {
                    tx.setRollbackOnly(); // nothing to save
                    return claimed;
                }
                ran.set(true);
                try {
                    chain.doFilter(toRun, answer);
                } catch (IOException | ServletException | RuntimeException ex) {
                    throw new ChainFailed(ex);
                }
                Result kept = keep(tx, userId, key, answer);
                if (kept.outcome() != Outcome.KEPT) {
                    tx.setRollbackOnly(); // the change and the key are undone together, quietly
                }
                return kept;
            });
        } catch (ChainFailed failed) { // already rolled back
            answer.copyBodyToResponse();
            Throwable cause = failed.getCause();
            if (cause instanceof IOException ex) {
                throw ex;
            }
            if (cause instanceof ServletException ex) {
                throw ex;
            }
            throw (RuntimeException) cause;
        } catch (RuntimeException ex) {
            if (!ran.get()) {
                throw ex; // the key couldn't be read or claimed: nothing ran
            }
            // The commit failed: nothing was saved, the answer included.
            log.warn("Couldn't save the change sent with Idempotency-Key {} of {}: {}", key, userId, ex.getMessage());
            result = new Result(Outcome.NOT_SAVED, null, ex);
        }

        switch (result.outcome()) {
            case KEPT, ERROR -> answer.copyBodyToResponse();
            case REPLAY -> replay(response, result.entry());
            case REUSED -> ProblemWriter.write(response, HttpStatus.valueOf(422), ErrorCodes.IDEMPOTENCY_KEY_REUSED,
                    "This Idempotency-Key was already used for a different change. Send a new key with each new change.");
            case BUSY -> stillRunning(response);
            case NOT_SAVED -> notSaved(response, result.error());
        }
    }

    /**
     * Claims the key for this request (null), or says what to answer instead. A retry of a request
     * that is still running waits here (that request's row isn't committed yet), then finds it done,
     * or claims the key if that request was undone. It waits a few seconds at most
     * (IdempotencyStore.CLAIM_LOCK_WAIT_SECONDS), then is asked to try again.
     */
    private Result claim(String userId, String key, String requestHash) {
        try {
            return store.withShortLockWait(() -> claimKey(userId, key, requestHash));
        } catch (PessimisticLockingFailureException | QueryTimeoutException timedOut) {
            // The first request with this key held its row longer than the claim waits for a lock.
            return Result.of(Outcome.BUSY);
        }
    }

    private Result claimKey(String userId, String key, String requestHash) {
        Instant now = time.now();
        if (store.start(userId, key, requestHash, now)) {
            return null;
        }
        IdempotencyStore.Entry entry = store.find(userId, key).orElse(null);
        if (entry == null) { // deleted meanwhile (expired): claim it again
            return store.start(userId, key, requestHash, now) ? null : Result.of(Outcome.BUSY);
        }
        if (!entry.requestHash().equals(requestHash)) {
            return Result.of(Outcome.REUSED);
        }
        if (entry.done()) {
            return new Result(Outcome.REPLAY, entry, null);
        }
        // Saved as "in progress": only rows kept before the request's transaction included them
        // can be, and they were cut off once they are old enough.
        if (!entry.createdAt().isBefore(now.minus(IdempotencyStore.ABANDONED_AFTER))
                || !store.takeOver(userId, key, entry.createdAt(), now)) {
            return Result.of(Outcome.BUSY);
        }
        return null;
    }

    /**
     * Reads an upload's parts before the transaction starts: the container keeps them for the
     * controller, so a slow phone connection doesn't hold a database connection and the key's lock for
     * the whole upload. A part that can't be read (too large...) fails the same way again when the
     * controller asks for it, and is answered there (413 upload_too_large...).
     */
    private static void receiveParts(HttpServletRequest request) {
        try {
            request.getParts();
        } catch (IOException | ServletException | IllegalStateException ex) {
            log.debug("Upload not read before its transaction: {}", ex.getMessage());
        }
    }

    /** After the request ran, in its transaction: keeps a successful answer. */
    private Result keep(TransactionStatus tx, String userId, String key, ContentCachingResponseWrapper answer) {
        int status = answer.getStatus();
        if (status < 200 || status >= 300) {
            return Result.of(Outcome.ERROR);
        }
        byte[] body = answer.getContentAsByteArray();
        if (body.length > MAX_KEPT_ANSWER || tx.isRollbackOnly()) {
            log.warn("Couldn't keep the answer for Idempotency-Key {} of {}: {}", key, userId, tx.isRollbackOnly()
                    ? "the change was marked to be undone" : "too large (" + body.length + " bytes)");
            return Result.of(Outcome.NOT_SAVED);
        }
        try {
            tx.flush(); // the change's pending writes: a refusal by the database shows up before the answer is kept
            store.finish(userId, key, status, answer.getContentType(), body);
            return Result.of(Outcome.KEPT);
        } catch (RuntimeException ex) {
            log.warn("Couldn't keep the answer for Idempotency-Key {} of {}: {}", key, userId, ex.getMessage());
            return new Result(Outcome.NOT_SAVED, null, ex);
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

    /**
     * The change was undone after the request had answered: that answer is dropped (it was only
     * cached) and this error goes out instead, worded like ApiExceptionHandler's.
     */
    private static void notSaved(HttpServletResponse response, RuntimeException error) throws IOException {
        // Nothing of the answer that was undone goes out (it was kept aside, never sent).
        if (!response.isCommitted()) response.resetBuffer();
        if (error instanceof OptimisticLockingFailureException) {
            ProblemWriter.write(response, HttpStatus.CONFLICT, ErrorCodes.VERSION_CONFLICT,
                    "Someone else changed this at the same time, so your change wasn't saved. Reload and try again.");
        } else if (error instanceof ConcurrencyFailureException || error instanceof DataIntegrityViolationException) {
            ProblemWriter.write(response, HttpStatus.CONFLICT, ErrorCodes.WRITE_CONFLICT,
                    "This change conflicts with other changes saved at the same time. Reload and try again.");
        } else {
            ProblemWriter.write(response, HttpStatus.INTERNAL_SERVER_ERROR, ErrorCodes.SERVER_ERROR,
                    "Something went wrong on the server. Try again.");
        }
    }

    /** The method, the path with its query, If-Match when sent, and the body (left out for uploads). */
    private static String hash(HttpServletRequest request, byte[] body) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String query = request.getQueryString();
            digest.update((request.getMethod() + " " + request.getRequestURI() + (query == null ? "" : "?" + query)
                    + "\n").getBytes(StandardCharsets.UTF_8));
            String ifMatch = request.getHeader("If-Match");
            if (ifMatch != null) { // without it, the same hash as before If-Match was compared
                digest.update(("If-Match: " + ifMatch.trim() + "\n").getBytes(StandardCharsets.UTF_8));
            }
            digest.update(body == null ? "multipart".getBytes(StandardCharsets.UTF_8) : body);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** An exception from the request itself, carried out of the transaction (which it rolls back). */
    private static final class ChainFailed extends RuntimeException {

        ChainFailed(Exception cause) {
            super(cause);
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
