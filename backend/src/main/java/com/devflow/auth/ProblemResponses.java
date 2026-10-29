package com.devflow.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.csrf.CsrfException;

/**
 * 401 and 403 answers from the security filters, in the same RFC 9457 problem
 * format as the controllers' errors (ApiExceptionHandler). These run before
 * any controller, so they write the JSON themselves. The messages are fixed
 * text without quotes, so no escaping is needed.
 */
final class ProblemResponses {

    static final String SIGN_IN_MESSAGE = "Sign in to continue.";
    static final String CSRF_MESSAGE = "Your session expired or this page is out of date. Reload the page and try again.";
    static final String FORBIDDEN_MESSAGE = "You don't have access to this.";

    private ProblemResponses() {
    }

    /** No signed-in session: an AuthenticationEntryPoint. */
    static void unauthorized(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException exception) throws IOException {
        write(response, HttpStatus.UNAUTHORIZED, SIGN_IN_MESSAGE);
    }

    /** Missing or wrong CSRF token, or another refusal: an AccessDeniedHandler. */
    static void forbidden(HttpServletRequest request, HttpServletResponse response,
            AccessDeniedException exception) throws IOException {
        write(response, HttpStatus.FORBIDDEN, exception instanceof CsrfException ? CSRF_MESSAGE : FORBIDDEN_MESSAGE);
    }

    private static void write(HttpServletResponse response, HttpStatus status, String detail) throws IOException {
        response.setStatus(status.value());
        response.setContentType("application/problem+json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase()
                + "\",\"status\":" + status.value() + ",\"detail\":\"" + detail + "\"}");
    }
}
