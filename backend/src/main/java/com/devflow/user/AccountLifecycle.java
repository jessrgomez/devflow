package com.devflow.user;

import java.time.Duration;
import java.time.Instant;

/**
 * The account removal policy, in one place: an account can be removed once it has been
 * deactivated, without interruption, for at least 30 days. Removal is a soft deletion
 * that an admin can undo; nothing is ever deleted automatically.
 */
public final class AccountLifecycle {

    public static final Duration REMOVAL_AFTER = Duration.ofDays(30);

    private AccountLifecycle() {
    }

    /** When a deactivated account becomes removable; null for active or removed accounts. */
    public static Instant removableFrom(User user) {
        if (user.isActive() || user.isRemoved() || user.getDeactivatedAt() == null) {
            return null;
        }
        return user.getDeactivatedAt().plus(REMOVAL_AFTER);
    }

    /** Deactivated, not removed, and deactivated at least 30 days ago (exactly 30 days counts). */
    public static boolean isEligibleForRemoval(User user, Instant now) {
        Instant from = removableFrom(user);
        return from != null && !now.isBefore(from);
    }
}
