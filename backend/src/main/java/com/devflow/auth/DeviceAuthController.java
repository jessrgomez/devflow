package com.devflow.auth;

import com.devflow.common.CurrentUser;
import com.devflow.common.ForbiddenException;
import com.devflow.common.TimeSource;
import com.devflow.common.UnauthorizedException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Signing in from the Android app (DeviceSessions). Browsers keep using /api/auth/login and their
 * session cookie; nothing here sets or reads a cookie.
 *
 * login, refresh and logout are called without a signed-in request (their body carries the
 * password or refresh token) and need no CSRF token: they don't use cookies, so another site can't
 * borrow anyone's sign-in through them (SecurityConfig).
 */
@RestController
@RequestMapping("/api/auth/device")
public class DeviceAuthController {

    static final String SIGNED_OUT_MESSAGE = "You were signed out. Sign in again to continue.";

    /** New tokens: send the access token as "Authorization: Bearer", keep the refresh token safe. */
    public record TokenResponse(String accessToken, String refreshToken, long expiresIn, SessionResponse session) {
    }

    public record LoginRequest(String email, String password, String deviceName) {
    }

    public record RefreshRequest(String refreshToken) {
    }

    public record LiveTicketResponse(String ticket, long expiresIn) {
    }

    public record SignedOutResponse(int signedOut) {
    }

    private final AuthService auth;
    private final DeviceSessions sessions;
    private final LiveTickets tickets;
    private final CurrentUser currentUser;
    private final TimeSource time;

    public DeviceAuthController(AuthService auth, DeviceSessions sessions, LiveTickets tickets, CurrentUser currentUser,
            TimeSource time) {
        this.time = time;
        this.auth = auth;
        this.sessions = sessions;
        this.tickets = tickets;
        this.currentUser = currentUser;
    }

    /** Email and password, like /api/auth/login (same checks, same limit on wrong passwords). */
    @PostMapping("/login")
    public TokenResponse login(@RequestBody LoginRequest request) {
        Instant checkedAt = time.now(); // before the password check: a password change during sign-in still counts
        String userId = auth.authenticate(new AuthRequests.Login(request.email(), request.password()));
        DeviceSessions.Tokens tokens = sessions.signIn(userId, request.deviceName(), checkedAt);
        return new TokenResponse(tokens.accessToken(), tokens.refreshToken(), tokens.expiresIn(), auth.sessionFor(userId));
    }

    /** New tokens for a refresh token (which stops working). 401: sign in again. */
    @PostMapping("/refresh")
    public TokenResponse refresh(@RequestBody RefreshRequest request) {
        DeviceSessions.Tokens tokens = sessions.refresh(request.refreshToken())
                .orElseThrow(() -> new UnauthorizedException(SIGNED_OUT_MESSAGE));
        return new TokenResponse(tokens.accessToken(), tokens.refreshToken(), tokens.expiresIn(), null);
    }

    /** Signs this phone out: both tokens stop working. Always 204. */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@RequestBody RefreshRequest request) {
        sessions.signOut(request.refreshToken());
    }

    /** Signs out every other phone of the signed-in person (from a browser: all of them). */
    @PostMapping("/sign-out-others")
    public SignedOutResponse signOutOthers(HttpServletRequest request) {
        return new SignedOutResponse(sessions.revokeAll(currentUser.id(), DeviceSessions.sessionIdOf(request),
                DeviceSessions.OTHER_DEVICES_SIGNED_OUT));
    }

    /** A one-time ticket to open the live connection (/api/live?ticket=...) within 30 seconds. App only. */
    @PostMapping("/live-ticket")
    public LiveTicketResponse liveTicket(HttpServletRequest request) {
        String sessionId = DeviceSessions.sessionIdOf(request);
        if (sessionId == null) {
            throw new ForbiddenException("Live tickets are for the DevFlow app. Browsers connect with their session.");
        }
        return new LiveTicketResponse(tickets.issue(sessionId), LiveTickets.LIFETIME.toSeconds());
    }
}
