package com.devflow.user;

import java.time.Instant;

/**
 * A person as admins see them on the Team page: their account state and where it is in
 * the removal policy (removableFrom and eligibleForRemoval are worked out by the server).
 */
public record AccountResponse(String id, String name, String initials, String email, String title,
        String avatarColor, String role, boolean active, Instant deactivatedAt, Instant removedAt,
        Instant removableFrom, boolean eligibleForRemoval) {

    public static AccountResponse from(User user, Instant now) {
        return new AccountResponse(user.getId(), user.getName(), user.getInitials(), user.getEmail(), user.getTitle(),
                user.getAvatarColor(), user.getRole().value(), user.isActive(), user.getDeactivatedAt(),
                user.getDeletedAt(), AccountLifecycle.removableFrom(user),
                AccountLifecycle.isEligibleForRemoval(user, now));
    }
}
