package com.devflow.auth;

import com.devflow.common.Ids;
import com.devflow.common.TimeSource;
import com.devflow.live.LiveUpdates;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sign-ins of the Android app (the device_sessions table). A browser keeps a session cookie; the
 * app, whose pages are not on the API's origin, gets tokens instead:
 *
 * <ul>
 * <li>An <b>access token</b>, sent with every request as {@code Authorization: Bearer}. It works
 * for 15 minutes (DeviceTokenFilter).</li>
 * <li>A <b>refresh token</b>, kept in the phone's secure storage, that gets a new pair of tokens.
 * Each use replaces it (rotation). The phone is signed out after 7 days without getting new tokens
 * and 30 days after signing in, whatever happens.</li>
 * <li>Any earlier refresh token of a phone used again means it was copied: the phone is signed out
 * ({@code refresh_reused}). The one exception: the token just replaced, within {@link #RETRY_WINDOW}
 * of its replacement, which is a phone that never got the answer (a dropped connection) asking
 * again. Earlier tokens are remembered as hashes (device_session_old_tokens) for this.</li>
 * </ul>
 *
 * Like browser sessions, a phone's sign-in ends when its account is deactivated or removed or its
 * password changes (SessionCheck, checked on every request and every refresh), and the rows say
 * why. Only SHA-256 hashes of the tokens are stored. Each token is 256 random bits, so a hash
 * can't be turned back into a token, and no slow hash is needed.
 */
@Component
public class DeviceSessions {

    /** Request attribute where DeviceTokenFilter leaves the ID of the phone's sign-in the request came with. */
    public static final String REQUEST_ATTRIBUTE = DeviceSessions.class.getName() + ".sessionId";

    public static final Duration ACCESS_LIFETIME = Duration.ofMinutes(15);
    public static final Duration IDLE_LIMIT = Duration.ofDays(7);
    public static final Duration MAX_LIFETIME = Duration.ofDays(30);
    /** A replaced refresh token sent again this soon is a retry after a lost answer, not a copy. */
    public static final Duration RETRY_WINDOW = Duration.ofSeconds(60);
    /** Rows that stopped working are deleted after this long. */
    static final Duration KEEP = Duration.ofDays(30);
    static final int DEVICE_NAME_MAX = 100;
    /** Signed-in phones per account; signing in on one more signs out the one signed in longest ago. */
    static final int MAX_PHONES = 10;
    static final String DEFAULT_DEVICE_NAME = "Android device";

    static final String ACCESS_PREFIX = "dfa_";
    static final String REFRESH_PREFIX = "dfr_";
    /** Our tokens: the prefix and 43 base64url characters (32 bytes). Anything else is not looked up. */
    private static final Pattern TOKEN = Pattern.compile("df[ar]_[A-Za-z0-9_-]{43}");

    // Why a phone was signed out (device_sessions.revoked_reason).
    static final String SIGNED_OUT = "signed_out";
    static final String PASSWORD_CHANGED = "password_changed";
    public static final String PASSWORD_RESET = "password_reset";
    public static final String DEACTIVATED = "deactivated";
    public static final String REMOVED = "removed";
    static final String REFRESH_REUSED = "refresh_reused";
    static final String EXPIRED = "expired";
    static final String OTHER_DEVICES_SIGNED_OUT = "other_devices_signed_out";
    static final String ACCOUNT_UNUSABLE = "account_unusable";
    static final String TOO_MANY_PHONES = "too_many_phones";

    /** New tokens for the phone. {@code expiresIn}: seconds the access token works. */
    public record Tokens(String sessionId, String accessToken, String refreshToken, long expiresIn) {
    }

    /** A phone's sign-in that works: whose it is, and when the password was last checked on it. */
    public record Active(String sessionId, String userId, Instant authenticatedAt) {

        /** The same form a browser session has, so the rest of the API treats both alike. */
        public UsernamePasswordAuthenticationToken authentication() {
            UsernamePasswordAuthenticationToken authentication =
                    UsernamePasswordAuthenticationToken.authenticated(userId, null, List.of());
            authentication.setDetails(new LoginDetails(authenticatedAt));
            return authentication;
        }
    }

    private record Row(String id, String userId, String refreshHash, String previousRefreshHash,
            Instant authenticatedAt, Instant refreshedAt, Instant expiresAt, Instant revokedAt) {
    }

    private final JdbcTemplate jdbc;
    private final TimeSource time;
    private final UserRepository users;
    private final LiveUpdates live;
    private final SecureRandom random = new SecureRandom();

    public DeviceSessions(JdbcTemplate jdbc, TimeSource time, UserRepository users, LiveUpdates live) {
        this.jdbc = jdbc;
        this.time = time;
        this.users = users;
        this.live = live;
    }

    /** The phone sign-in a request came with (an app token), or null for browsers and signed-out requests. */
    public static String sessionIdOf(HttpServletRequest request) {
        return request.getAttribute(REQUEST_ATTRIBUTE) instanceof String id ? id : null;
    }

    /**
     * A new sign-in, after the password was checked (AuthService.authenticate) at {@code checkedAt}
     * (taken before the check, so a password change that lands during sign-in still signs it out).
     * An account keeps at most {@link #MAX_PHONES} signed-in phones: the oldest go.
     */
    @Transactional
    public Tokens signIn(String userId, String deviceName, Instant checkedAt) {
        Instant now = time.now();
        String id = Ids.newId("ds");
        String access = newToken(ACCESS_PREFIX);
        String refresh = newToken(REFRESH_PREFIX);
        Instant expiresAt = now.plus(MAX_LIFETIME);
        Instant accessExpiresAt = earliest(now.plus(ACCESS_LIFETIME), expiresAt);
        jdbc.update("insert into device_sessions (id, user_id, device_name, access_token_hash, access_expires_at,"
                + " refresh_token_hash, authenticated_at, created_at, refreshed_at, expires_at)"
                + " values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, userId, deviceName(deviceName), hash(access), ts(accessExpiresAt), hash(refresh), ts(checkedAt),
                ts(now), ts(now), ts(expiresAt));
        List<String> active = jdbc.queryForList("select id from device_sessions where user_id = ? and revoked_at is null"
                + " order by created_at desc, id for update", String.class, userId);
        if (active.size() > MAX_PHONES) {
            revoke(active.subList(MAX_PHONES, active.size()), TOO_MANY_PHONES, now);
        }
        return new Tokens(id, access, refresh, Duration.between(now, accessExpiresAt).toSeconds());
    }

    /** The sign-in an access token belongs to, while it works. */
    public Optional<Active> findByAccessToken(String accessToken) {
        if (!isToken(accessToken, ACCESS_PREFIX)) {
            return Optional.empty();
        }
        return jdbc.query("select id, user_id, authenticated_at from device_sessions"
                        + " where access_token_hash = ? and revoked_at is null and access_expires_at > ?",
                (row, n) -> active(row), hash(accessToken), ts(time.now())).stream().findFirst();
    }

    /** A sign-in by its ID, while it hasn't been revoked or run out (for live tickets). */
    public Optional<Active> findActive(String sessionId) {
        Instant now = time.now();
        return jdbc.query("select id, user_id, authenticated_at from device_sessions where id = ? and revoked_at is null"
                        + " and expires_at > ? and refreshed_at > ?",
                (row, n) -> active(row), sessionId, ts(now), ts(now.minus(IDLE_LIMIT))).stream().findFirst();
    }

    /**
     * New tokens for a refresh token, replacing both old ones. Empty when the phone must sign in
     * again: unknown token, signed out, expired, the account can no longer sign in, or a copied
     * token (which also signs the phone out).
     */
    @Transactional
    public Optional<Tokens> refresh(String refreshToken) {
        if (!isToken(refreshToken, REFRESH_PREFIX)) {
            return Optional.empty();
        }
        String presented = hash(refreshToken);
        Instant now = time.now();
        Row row = lockSessionOf(presented);
        if (row == null || row.revokedAt() != null) {
            return Optional.empty();
        }
        boolean retry = false;
        if (!presented.equals(row.refreshHash())) {
            if (!presented.equals(row.previousRefreshHash()) || now.isAfter(row.refreshedAt().plus(RETRY_WINDOW))) {
                // An earlier refresh token of this phone: someone else has a copy.
                revoke(List.of(row.id()), REFRESH_REUSED, now);
                return Optional.empty();
            }
            retry = true; // the one just replaced, right away: the phone never got the answer to its refresh
        }
        if (!now.isBefore(row.expiresAt()) || !now.isBefore(row.refreshedAt().plus(IDLE_LIMIT))) {
            revoke(List.of(row.id()), EXPIRED, now);
            return Optional.empty();
        }
        User account = users.findById(row.userId()).orElse(null);
        Active active = new Active(row.id(), row.userId(), row.authenticatedAt());
        if (!SessionCheck.isStillValid(account, active.authentication())) {
            revoke(List.of(row.id()), ACCOUNT_UNUSABLE, now);
            return Optional.empty();
        }

        String access = newToken(ACCESS_PREFIX);
        String refresh = newToken(REFRESH_PREFIX);
        Instant accessExpiresAt = earliest(now.plus(ACCESS_LIFETIME), row.expiresAt());
        // Every refresh token this phone had is remembered (hashes only), so using any of them again is noticed.
        jdbc.update("insert ignore into device_session_old_tokens (token_hash, session_id) values (?, ?)",
                row.refreshHash(), row.id());
        // A retry keeps the original "replaced at" time, so the retry window doesn't keep growing.
        jdbc.update("update device_sessions set access_token_hash = ?, access_expires_at = ?, refresh_token_hash = ?,"
                        + " previous_refresh_hash = ?, refreshed_at = ? where id = ?",
                hash(access), ts(accessExpiresAt), hash(refresh), presented, ts(retry ? row.refreshedAt() : now),
                row.id());
        return Optional.of(new Tokens(row.id(), access, refresh, Duration.between(now, accessExpiresAt).toSeconds()));
    }

    /** Signs a phone out with its refresh token. Unknown or already signed-out tokens are fine. */
    @Transactional
    public void signOut(String refreshToken) {
        if (!isToken(refreshToken, REFRESH_PREFIX)) {
            return;
        }
        Row row = lockSessionOf(hash(refreshToken));
        if (row != null && row.revokedAt() == null) {
            revoke(List.of(row.id()), SIGNED_OUT, time.now());
        }
    }

    /** Signs out every phone of the account except {@code keepSessionId} (may be null). Returns how many. */
    @Transactional
    public int revokeAll(String userId, String keepSessionId, String reason) {
        List<String> ids = jdbc.queryForList("select id from device_sessions where user_id = ? and revoked_at is null"
                + " for update", String.class, userId);
        List<String> revoked = new ArrayList<>(ids);
        revoked.remove(keepSessionId);
        revoke(revoked, reason, time.now());
        return revoked.size();
    }

    /**
     * The account's password was just changed ({@code changedAt}). Changed on a phone, that phone
     * stays signed in: its password was checked now. Every other phone is signed out.
     */
    @Transactional
    public void passwordChanged(String userId, String onSessionId, Instant changedAt) {
        if (onSessionId != null) {
            jdbc.update("update device_sessions set authenticated_at = ? where id = ? and user_id = ?",
                    ts(changedAt), onSessionId, userId);
        }
        revokeAll(userId, onSessionId, PASSWORD_CHANGED);
    }

    /** Which of these sign-ins no longer work (revoked, or run out). For open live connections. */
    public List<String> endedAmong(List<String> sessionIds) {
        if (sessionIds.isEmpty()) {
            return List.of();
        }
        Instant now = time.now();
        String placeholders = String.join(",", sessionIds.stream().map(id -> "?").toList());
        List<Object> args = new ArrayList<>(sessionIds);
        args.add(ts(now));
        args.add(ts(now.minus(IDLE_LIMIT)));
        List<String> working = jdbc.queryForList("select id from device_sessions where id in (" + placeholders
                + ") and revoked_at is null and expires_at > ? and refreshed_at > ?", String.class, args.toArray());
        return sessionIds.stream().filter(id -> !working.contains(id)).toList();
    }

    @Scheduled(fixedRate = 6, initialDelay = 1, timeUnit = TimeUnit.HOURS)
    public void deleteOld() {
        Instant cutoff = time.now().minus(KEEP);
        jdbc.update("delete from device_sessions where revoked_at < ? or expires_at < ? or refreshed_at < ?",
                ts(cutoff), ts(cutoff), ts(cutoff.minus(IDLE_LIMIT)));
    }

    private void revoke(List<String> ids, String reason, Instant now) {
        if (ids.isEmpty()) {
            return;
        }
        for (String id : ids) {
            jdbc.update("update device_sessions set revoked_at = ?, revoked_reason = ? where id = ? and revoked_at is null",
                    ts(now), reason, id);
        }
        live.deviceSessionsEnded(ids); // their live connections close once this commits
    }

    /**
     * The phone sign-in a refresh token belongs to (its current, previous or any older one), locked
     * for this transaction; null for a token never issued. Found first without a lock, then locked by
     * ID and read again: a locking read that finds nothing would lock index gaps, and a stream of
     * made-up tokens could then hold up real refreshes.
     */
    private Row lockSessionOf(String tokenHash) {
        String id = jdbc.queryForList("select id from device_sessions where refresh_token_hash = ? or previous_refresh_hash = ?"
                + " union select session_id from device_session_old_tokens where token_hash = ?", String.class,
                tokenHash, tokenHash, tokenHash).stream().findFirst().orElse(null);
        if (id == null) {
            return null;
        }
        return jdbc.query("select id, user_id, refresh_token_hash, previous_refresh_hash, authenticated_at, refreshed_at,"
                        + " expires_at, revoked_at from device_sessions where id = ? for update",
                (row, n) -> new Row(row.getString("id"), row.getString("user_id"), row.getString("refresh_token_hash"),
                        row.getString("previous_refresh_hash"), instant(row, "authenticated_at"),
                        instant(row, "refreshed_at"), instant(row, "expires_at"), instant(row, "revoked_at")),
                id).stream().findFirst().orElse(null);
    }

    private static Active active(ResultSet row) throws SQLException {
        return new Active(row.getString("id"), row.getString("user_id"), instant(row, "authenticated_at"));
    }

    private String newToken(String prefix) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return prefix + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static boolean isToken(String token, String prefix) {
        return token != null && token.startsWith(prefix) && TOKEN.matcher(token).matches();
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    static String deviceName(String name) {
        String trimmed = name == null ? "" : name.strip().replaceAll("\\p{Cntrl}", "");
        if (trimmed.isEmpty()) {
            return DEFAULT_DEVICE_NAME;
        }
        return trimmed.length() > DEVICE_NAME_MAX ? trimmed.substring(0, DEVICE_NAME_MAX) : trimmed;
    }

    private static Instant earliest(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }

    private static Timestamp ts(Instant instant) {
        return Timestamp.from(instant);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
