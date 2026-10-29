package com.devflow.auth;

import com.devflow.common.CurrentUser;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Instant;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Re-checks the account behind a session on every request. A session is
 * signed out at once when its account was deactivated, lost its password, or
 * changed its password after the session started. Otherwise the fresh account
 * (with its current role) is left for {@link CurrentUser}.
 *
 * Created by SecurityConfig, not as a @Component, so it isn't also registered
 * as a plain servlet filter.
 */
class ActiveAccountFilter extends OncePerRequestFilter {

    private final UserRepository users;

    ActiveAccountFilter(UserRepository users) {
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof UsernamePasswordAuthenticationToken token && token.isAuthenticated()
                && token.getPrincipal() instanceof String userId) {
            User account = users.findById(userId).orElse(null);
            if (isStillValid(account, token)) {
                request.setAttribute(CurrentUser.REQUEST_ATTRIBUTE, account);
            } else {
                SecurityContextHolder.clearContext();
                HttpSession session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
            }
        }
        chain.doFilter(request, response);
    }

    static boolean isStillValid(User account, Authentication session) {
        if (account == null || !account.isActive() || account.getPasswordHash() == null) {
            return false;
        }
        Instant passwordChangedAt = account.getPasswordChangedAt();
        if (passwordChangedAt == null) {
            return true;
        }
        return session.getDetails() instanceof LoginDetails details
                && !details.signedInAt().isBefore(passwordChangedAt);
    }
}
