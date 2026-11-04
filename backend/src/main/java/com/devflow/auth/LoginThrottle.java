package com.devflow.auth;

import com.devflow.common.TimeSource;
import com.devflow.common.TooManyRequestsException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Slows down password guessing: after 5 wrong passwords for an email within
 * 15 minutes, sign-in for that email is refused until the oldest of those
 * attempts is 15 minutes old.
 *
 * Kept in memory, so it resets when the API restarts and isn't shared between
 * several API instances. That's enough for a single server; a shared store
 * (e.g. Redis) would be needed when running more than one.
 */
@Component
public class LoginThrottle {

    public static final int MAX_FAILURES = 5;
    public static final Duration WINDOW = Duration.ofMinutes(15);
    private static final int CLEANUP_THRESHOLD = 10_000;

    private final Map<String, Deque<Instant>> failuresByEmail = new HashMap<>();
    private final TimeSource time;

    public LoginThrottle(TimeSource time) {
        this.time = time;
    }

    /** Throws a 429 if this email has had too many recent failures. */
    public synchronized void check(String email) {
        Instant now = time.now();
        Deque<Instant> failures = recentFailures(email, now);
        if (failures.size() >= MAX_FAILURES) {
            Duration wait = Duration.between(now, failures.peekFirst().plus(WINDOW));
            long minutes = Math.max(1, (wait.toSeconds() + 59) / 60);
            throw new TooManyRequestsException("Too many sign-in attempts. Try again in " + minutes
                    + (minutes == 1 ? " minute." : " minutes."), wait);
        }
    }

    public synchronized void recordFailure(String email) {
        Instant now = time.now();
        if (failuresByEmail.size() > CLEANUP_THRESHOLD) {
            failuresByEmail.keySet().removeIf(key -> recentFailures(key, now).isEmpty());
        }
        failuresByEmail.computeIfAbsent(email, key -> new ArrayDeque<>()).addLast(now);
    }

    public synchronized void reset(String email) {
        failuresByEmail.remove(email);
    }

    /** Forgets every failure. Only for tests, which share one throttle between them. */
    synchronized void clear() {
        failuresByEmail.clear();
    }

    private Deque<Instant> recentFailures(String email, Instant now) {
        Deque<Instant> failures = failuresByEmail.getOrDefault(email, new ArrayDeque<>());
        while (!failures.isEmpty() && !failures.peekFirst().plus(WINDOW).isAfter(now)) {
            failures.removeFirst();
        }
        return failures;
    }
}
