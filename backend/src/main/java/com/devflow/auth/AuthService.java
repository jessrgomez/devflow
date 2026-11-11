package com.devflow.auth;

import com.devflow.audit.AuditService;
import com.devflow.common.CurrentUser;
import com.devflow.common.FieldErrors;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.UnauthorizedException;
import com.devflow.live.LiveUpdates;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Checking passwords: signing in and changing your own password. */
@Service
public class AuthService {

    /** The same answer for an unknown email, a wrong password and a deactivated account. */
    static final String WRONG_CREDENTIALS = "The email or password is incorrect.";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final LoginThrottle throttle;
    private final CurrentUser currentUser;
    private final TimeSource time;

    /** Compared against when there is no real hash, so an unknown email takes as long as a wrong password. */
    private final String timingDummyHash;
    private final LiveUpdates live;
    private final AuditService audit;
    private final RoleGrantsStore grants;
    private final DeviceSessions deviceSessions;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, LoginThrottle throttle,
            CurrentUser currentUser, TimeSource time, LiveUpdates live, AuditService audit, RoleGrantsStore grants,
            DeviceSessions deviceSessions) {
        this.deviceSessions = deviceSessions;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.throttle = throttle;
        this.currentUser = currentUser;
        this.time = time;
        this.live = live;
        this.audit = audit;
        this.grants = grants;
        this.timingDummyHash = passwordEncoder.encode("devflow-timing-dummy");
    }

    /** The current session: signed in (with the account) or not. */
    @Transactional(readOnly = true)
    public SessionResponse currentSession() {
        return currentUser.isSignedIn() ? SessionResponse.signedIn(currentUser.user(), grants.current()) : SessionResponse.signedOut();
    }

    @Transactional(readOnly = true)
    public SessionResponse sessionFor(String userId) {
        return users.findById(userId).map(user -> SessionResponse.signedIn(user, grants.current())).orElseGet(SessionResponse::signedOut);
    }

    /** Checks an email and password and returns the user's ID; 400, 401 or 429 otherwise. */
    @Transactional(readOnly = true)
    public String authenticate(AuthRequests.Login request) {
        String email = Text.trim(request.email());
        String password = Objects.requireNonNullElse(request.password(), "");
        FieldErrors errors = new FieldErrors();
        if (email.isEmpty()) {
            errors.add("email", "Enter your email address.");
        }
        if (password.isEmpty()) {
            errors.add("password", "Enter your password.");
        }
        errors.throwIfAny();

        String throttleKey = "login:" + email.toLowerCase(Locale.ROOT);
        throttle.check(throttleKey);
        User user = users.findByEmailIgnoreCase(email).orElse(null);
        if (!passwordMatches(user, password) || !user.isActive() || user.isRemoved()) {
            throttle.recordFailure(throttleKey);
            throw new UnauthorizedException(WRONG_CREDENTIALS);
        }
        throttle.reset(throttleKey);
        return user.getId();
    }

    /**
     * Changes the signed-in user's password. Their other sessions are signed out (see
     * ActiveAccountFilter), and so are their phones, except the one it was changed on
     * ({@code onDeviceSessionId}, null from a browser).
     */
    @Transactional
    public void changePassword(AuthRequests.PasswordChange request, String onDeviceSessionId) {
        User user = users.findById(currentUser.id()).orElseThrow(() -> new UnauthorizedException("Sign in to continue."));
        String current = Objects.requireNonNullElse(request.currentPassword(), "");
        String next = Objects.requireNonNullElse(request.newPassword(), "");
        String throttleKey = "password-change:" + user.getId();
        throttle.check(throttleKey);

        FieldErrors errors = new FieldErrors();
        if (current.isEmpty()) {
            errors.add("currentPassword", "Enter your current password.");
        } else if (!passwordMatches(user, current)) {
            throttle.recordFailure(throttleKey);
            errors.add("currentPassword", "That isn't your current password.");
        }
        PasswordRules.check(errors, "newPassword", next, user.getEmail());
        if (errors.isEmpty() && next.equals(current)) {
            errors.add("newPassword", "Choose a password that's different from your current one.");
        }
        errors.throwIfAny();

        throttle.reset(throttleKey);
        Instant now = time.now();
        user.setPassword(passwordEncoder.encode(next), now);
        deviceSessions.passwordChanged(user.getId(), onDeviceSessionId, now);
        audit.accountEvent("account.password_changed", user.getId(), user.getName() + " changed their password");
        live.accountChanged(user.getId());
    }

    private boolean passwordMatches(User user, String password) {
        if (user == null || user.getPasswordHash() == null || PasswordRules.tooManyBytes(password)) {
            passwordEncoder.matches("devflow-timing-dummy", timingDummyHash);
            return false;
        }
        return passwordEncoder.matches(password, user.getPasswordHash());
    }
}
