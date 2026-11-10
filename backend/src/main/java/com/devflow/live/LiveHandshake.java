package com.devflow.live;

import com.devflow.auth.DeviceSessions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.List;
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
 * Ties a new live connection to the sign-in that opened it: a browser's session, or a phone's
 * sign-in (a one-time ticket, see DeviceTokenFilter). The security filters have already checked it
 * (like any /api request), so this only records whose connection it is.
 *
 * Pages of the Android app (appOrigins) may only connect with a ticket, never with a cookie.
 */
class LiveHandshake implements HandshakeInterceptor {

    static final String USER_ID = "devflow.userId";
    static final String AUTHENTICATION = "devflow.authentication";
    static final String HTTP_SESSION_ID = "devflow.httpSessionId";
    static final String DEVICE_SESSION_ID = "devflow.deviceSessionId";

    private final List<String> appOrigins;

    LiveHandshake(List<String> appOrigins) {
        this.appOrigins = appOrigins;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
            Map<String, Object> attributes) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        HttpServletRequest servlet = request instanceof ServletServerHttpRequest server ? server.getServletRequest() : null;
        if (servlet == null || !(authentication instanceof UsernamePasswordAuthenticationToken token
                && token.isAuthenticated() && token.getPrincipal() instanceof String userId)) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        String deviceSessionId = DeviceSessions.sessionIdOf(servlet);
        HttpSession session = servlet.getSession(false);
        String origin = servlet.getHeader("Origin");
        boolean fromApp = origin != null && appOrigins.contains(origin);
        if (deviceSessionId != null) {
            attributes.put(DEVICE_SESSION_ID, deviceSessionId);
        } else if (session != null && !fromApp) {
            attributes.put(HTTP_SESSION_ID, session.getId());
        } else {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        attributes.put(USER_ID, userId);
        attributes.put(AUTHENTICATION, authentication);
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
            Exception exception) {
    }
}
