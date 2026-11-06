package com.devflow.auth;

import com.devflow.user.User;
import com.devflow.user.UserResponse;
import java.util.List;

/**
 * Who is signed in, and what they may do. `permissions` are the {@link Permission} values the
 * role permission matrix gives the user's workspace role, e.g. ["projects.manage", ...].
 */
public record SessionResponse(boolean authenticated, UserResponse user, List<String> permissions) {

    static SessionResponse signedOut() {
        return new SessionResponse(false, null, List.of());
    }

    static SessionResponse signedIn(User user, RoleGrants grants) {
        return new SessionResponse(true, UserResponse.from(user), grants.workspaceValues(user.getRole()));
    }
}
