package com.devflow.live;

import jakarta.servlet.http.HttpSession;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Ties a new live connection to the signed-in session that opened it. The
 * security filters have already checked the session (like any /api request),
 * so this only records whose connection it is.
 */
class LiveHandshake implements HandshakeInterceptor {

    static final String USER_ID = "devflow.userId";
    static final String AUTHENTICATION = "devflow.authentication";
    static final String HTTP_SESSION_ID = "devflow.httpSessionId";

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
            Map<String, Object> attributes) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        HttpSession session = request instanceof ServletServerHttpRequest servlet
                ? servlet.getServletRequest().getSession(false)
                : null;
        if (!(authentication instanceof UsernamePasswordAuthenticationToken token && token.isAuthenticated()
                && token.getPrincipal() instanceof String userId) || session == null) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        attributes.put(USER_ID, userId);
        attributes.put(AUTHENTICATION, authentication);
        attributes.put(HTTP_SESSION_ID, session.getId());
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
            Exception exception) {
    }
}
