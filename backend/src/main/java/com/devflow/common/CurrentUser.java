package com.devflow.common;

import org.springframework.stereotype.Component;

/**
 * The signed-in user. Until Phase 7 adds sign-in, every request acts as the
 * user configured in devflow.current-user-id (u-1, Alex Rivera, in the demo data).
 * Phase 7 replaces this with the authenticated user; callers don't change.
 */
@Component
public class CurrentUser {

    private final String id;

    public CurrentUser(DevflowProperties properties) {
        this.id = properties.currentUserId();
    }

    public String id() {
        return id;
    }
}
