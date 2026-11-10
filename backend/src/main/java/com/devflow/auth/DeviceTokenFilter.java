package com.devflow.auth;

import com.devflow.common.ErrorCodes;
import com.devflow.common.ProblemWriter;
import com.devflow.live.LiveConfig;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Signs in requests from the Android app: {@code Authorization: Bearer <access token>}
 * (DeviceSessions), or, for the live connection only, {@code GET /api/live?ticket=...}
 * (LiveTickets). The request then counts as signed in exactly like one with a browser session, and
 * ActiveAccountFilter checks the account next.
 *
 * A token that doesn't work is answered 401 at once. It never falls back to a session cookie sent
 * along, so a Bearer header (which skips the CSRF check, see SecurityConfig) can't be paired with
 * someone's cookie. Nothing is stored in a session: each request carries its own token.
 *
 * /api/integrations/** has Bearer tokens of its own (CI), checked by its endpoints.
 * Created by SecurityConfig, not as a @Component, so it isn't also registered as a plain servlet filter.
 */
class DeviceTokenFilter extends OncePerRequestFilter {

    static final String BEARER = "Bearer ";
    static final String TICKET_PARAMETER = "ticket";

    private final DeviceSessions sessions;
    private final LiveTickets tickets;

    DeviceTokenFilter(DeviceSessions sessions, LiveTickets tickets) {
        this.sessions = sessions;
        this.tickets = tickets;
    }

    /** Paths with no sign-in of their own: their body carries the password or refresh token. */
    static final Set<String> TOKEN_ENDPOINTS = Set.of("/api/auth/device/login", "/api/auth/device/refresh",
            "/api/auth/device/logout");

    static boolean hasBearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        return header != null && header.regionMatches(true, 0, BEARER, 0, BEARER.length());
    }

    /**
     * Whether the request was signed in with a working app token here, and so skips the CSRF check
     * (SecurityConfig). Runs before the CSRF check and sign-out: a made-up token never gets that far.
     */
    static boolean signedInWithToken(HttpServletRequest request) {
        return DeviceSessions.sessionIdOf(request) != null;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.startsWith("/api/") || path.startsWith("/api/integrations/") || TOKEN_ENDPOINTS.contains(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<DeviceSessions.Active> active;
        if (hasBearerToken(request)) {
            active = sessions.findByAccessToken(request.getHeader("Authorization").substring(BEARER.length()).strip());
        } else if (isLiveHandshake(request) && request.getParameter(TICKET_PARAMETER) != null) {
            active = tickets.redeem(request.getParameter(TICKET_PARAMETER));
        } else {
            chain.doFilter(request, response);
            return;
        }
        if (active.isEmpty()) {
            ProblemWriter.write(response, HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, ProblemResponses.SIGN_IN_MESSAGE);
            return;
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(active.get().authentication());
        SecurityContextHolder.setContext(context);
        request.setAttribute(DeviceSessions.REQUEST_ATTRIBUTE, active.get().sessionId());
        chain.doFilter(request, response);
    }

    private static boolean isLiveHandshake(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return "GET".equals(request.getMethod()) && LiveConfig.PATH.equals(path);
    }
}
