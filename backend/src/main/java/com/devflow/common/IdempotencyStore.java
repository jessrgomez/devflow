package com.devflow.common;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The idempotency_keys table (IdempotencyFilter): one row per user and key, "in_progress" while the
 * first request runs, then "done" with its answer. The calls join the request's transaction, so the
 * row is saved (or undone) together with the change; a retry that arrives meanwhile waits on the
 * uncommitted row until the first request has finished.
 */
@Component
public class IdempotencyStore {

    /** How long an answer is kept: well past the time a device may stay offline before syncing. */
    static final Duration KEEP = Duration.ofDays(30);

    /**
     * A request still "in progress" after this long was cut off (the server stopped before it
     * finished), so a retry may run it again rather than wait forever. Since the row is saved with
     * the change, only rows kept by earlier versions of the server can be left in progress.
     */
    static final Duration ABANDONED_AFTER = Duration.ofMinutes(10);

    /**
     * How long claiming a key waits for another request that holds it (instead of MySQL's
     * innodb_lock_wait_timeout, 50 s by default, which the request's own changes keep).
     */
    static final int CLAIM_LOCK_WAIT_SECONDS = 5;

    static final String IN_PROGRESS = "in_progress";
    static final String DONE = "done";

    private final JdbcTemplate jdbc;
    private final TimeSource time;

    public IdempotencyStore(JdbcTemplate jdbc, TimeSource time) {
        this.jdbc = jdbc;
        this.time = time;
    }

    /** A kept key: the request it was first used with and, once done, its answer. */
    record Entry(String requestHash, String state, Integer status, String contentType, byte[] body,
            Instant createdAt) {

        boolean done() {
            return DONE.equals(state);
        }
    }

    /**
     * Runs the claim (start, find, takeOver, in the request's transaction) with lock waits cut to
     * {@link #CLAIM_LOCK_WAIT_SECONDS}: past that, MySQL stops the statement (only the statement; the
     * transaction stays usable) and Spring raises CannotAcquireLockException. The session's own
     * value is put back afterwards, since the connection returns to the pool.
     *
     * A session setting rather than a JDBC query timeout: Connector/J enforces those by opening a
     * second connection to send KILL QUERY, which can fail under a connection limit and can hit
     * the next statement instead; this stays on the same connection and only limits lock waits.
     */
    <T> T withShortLockWait(Supplier<T> claim) {
        jdbc.update("set @devflow_lock_wait = @@session.innodb_lock_wait_timeout,"
                + " session innodb_lock_wait_timeout = " + CLAIM_LOCK_WAIT_SECONDS);
        try {
            return claim.get();
        } finally {
            jdbc.update("set session innodb_lock_wait_timeout = @devflow_lock_wait");
        }
    }

    /**
     * Claims the key for a request that is about to run; false when the key is already taken. While
     * another running request holds it, this waits until that one ends (or the lock wait times out).
     */
    boolean start(String userId, String key, String requestHash, Instant now) {
        try {
            jdbc.update("insert into idempotency_keys (user_id, idempotency_key, request_hash, state, created_at)"
                    + " values (?, ?, ?, ?, ?)", userId, key, requestHash, IN_PROGRESS, Timestamp.from(now));
            return true;
        } catch (DuplicateKeyException taken) {
            return false;
        }
    }

    /**
     * The kept key, read as last committed ("for share"): a plain read would fix the transaction's
     * snapshot here, before the request it may go on to run.
     */
    Optional<Entry> find(String userId, String key) {
        List<Entry> found = jdbc.query("select request_hash, state, response_status, response_type, response_body,"
                + " created_at from idempotency_keys where user_id = ? and idempotency_key = ? for share",
                (row, i) -> new Entry(row.getString("request_hash"), row.getString("state"),
                        (Integer) row.getObject("response_status"), row.getString("response_type"),
                        row.getBytes("response_body"), row.getTimestamp("created_at").toInstant()),
                userId, key);
        return found.stream().findFirst();
    }

    /**
     * Claims an abandoned key (still in progress since {@code startedAt}) for a retry. Only one
     * retry wins: the row must still be the one that was read.
     */
    boolean takeOver(String userId, String key, Instant startedAt, Instant now) {
        return jdbc.update("update idempotency_keys set created_at = ? where user_id = ? and idempotency_key = ?"
                + " and state = ? and created_at = ?", Timestamp.from(now), userId, key, IN_PROGRESS,
                Timestamp.from(startedAt)) == 1;
    }

    /** Keeps the answer, which a retry with the same key then gets. */
    void finish(String userId, String key, int status, String contentType, byte[] body) {
        jdbc.update("update idempotency_keys set state = ?, response_status = ?, response_type = ?, response_body = ?"
                + " where user_id = ? and idempotency_key = ?", DONE, status, contentType, body, userId, key);
    }

    @Scheduled(fixedRate = 6, initialDelay = 1, timeUnit = TimeUnit.HOURS)
    public void deleteExpired() {
        jdbc.update("delete from idempotency_keys where created_at < ?", Timestamp.from(time.now().minus(KEEP)));
    }
}
