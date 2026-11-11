package com.devflow.auth;

import com.devflow.common.CurrentUser;
import com.devflow.common.TimeSource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sessions. Signing out is POST /api/auth/logout, handled by Spring Security
 * itself (see SecurityConfig): it ends the session and answers 204.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;
    private final CurrentUser currentUser;
    private final SessionAuthenticationStrategy sessionStrategy;
    private final SecurityContextRepository securityContextRepository;
    private final TimeSource time;
    private final com.devflow.settings.SettingsService settings;

    public AuthController(com.devflow.settings.SettingsService settings, AuthService auth, CurrentUser currentUser,
            SessionAuthenticationStrategy sessionStrategy,
            SecurityContextRepository securityContextRepository, TimeSource time) {
        this.auth = auth;
        this.currentUser = currentUser;
        this.sessionStrategy = sessionStrategy;
        this.securityContextRepository = securityContextRepository;
        this.time = time;
        this.settings = settings;
    }

    /**
     * Who is signed in. Always 200, with authenticated: false when nobody is (no error in the browser
     * console). Also hands out the CSRF cookie the frontend needs before it can sign in.
     */
    @GetMapping("/session")
    public SessionResponse session(HttpServletRequest request) {
        issueCsrfCookie(request);
        return auth.currentSession();
    }

    @PostMapping("/login")
    public SessionResponse login(@RequestBody AuthRequests.Login request, HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        String userId = auth.authenticate(request);
        startSession(userId, httpRequest, httpResponse);
        return auth.sessionFor(userId);
    }

    /**
     * Changes your password and keeps this session signed in; every other session is signed out.
     * From the Android app, "this session" is the phone's sign-in (no browser session is started).
     */
    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@RequestBody AuthRequests.PasswordChange request, HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        String deviceSessionId = DeviceSessions.sessionIdOf(httpRequest);
        auth.changePassword(request, deviceSessionId);
        if (deviceSessionId == null) {
            startSession(currentUser.id(), httpRequest, httpResponse);
        }
    }

    private void startSession(String userId, HttpServletRequest request, HttpServletResponse response) {
        UsernamePasswordAuthenticationToken authentication =
                UsernamePasswordAuthenticationToken.authenticated(userId, null, List.of());
        authentication.setDetails(new LoginDetails(time.now()));

        // New session ID and new CSRF token, so nothing from before sign-in can be reused.
        sessionStrategy.onAuthentication(authentication, request, response);

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        // Signed out after this long without a request (Settings > Workspace; applies from the next sign-in).
        request.getSession().setMaxInactiveInterval(settings.sessionTimeoutSeconds());

        issueCsrfCookie(request);
    }

    /** Spring Security creates CSRF tokens lazily; reading it now makes sure its cookie goes out with this response. */
    private static void issueCsrfCookie(HttpServletRequest request) {
        if (request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) {
            token.getToken();
        }
    }
}
