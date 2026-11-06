package com.devflow.common;

import com.devflow.auth.Permission;
import com.devflow.auth.Role;
import com.devflow.auth.RoleGrantsStore;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * The signed-in user of the current request. The session holds only the user's
 * ID; the account itself (role, active) is read from the database on every
 * request by ActiveAccountFilter, so a role change applies immediately.
 */
@Component
public class CurrentUser {

    /** Request attribute where ActiveAccountFilter leaves the signed-in account. */
    public static final String REQUEST_ATTRIBUTE = CurrentUser.class.getName() + ".account";

    private final UserRepository users;
    private final RoleGrantsStore grants;

    public CurrentUser(UserRepository users, RoleGrantsStore grants) {
        this.users = users;
        this.grants = grants;
    }

    public boolean isSignedIn() {
        return signedInUserId() != null;
    }

    /** The signed-in user's ID, or a 401 when nobody is signed in. */
    public String id() {
        String userId = signedInUserId();
        if (userId == null) {
            throw new UnauthorizedException("Sign in to continue.");
        }
        return userId;
    }

    private static String signedInUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof UsernamePasswordAuthenticationToken token && token.isAuthenticated()
                && token.getPrincipal() instanceof String userId) {
            return userId;
        }
        return null;
    }

    /** The signed-in user's account. */
    public User user() {
        String id = id();
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null
                && request.getAttribute(REQUEST_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) instanceof User account
                && account.getId().equals(id)) {
            return account;
        }
        return users.findById(id).orElseThrow(() -> new UnauthorizedException("Sign in to continue."));
    }

    public Role role() {
        return user().getRole();
    }

    /** A workspace permission of the user's role, as the role permission matrix gives it. */
    public boolean can(Permission permission) {
        return grants.current().has(role(), permission);
    }
}
