package com.devflow.user;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A person as the frontend sees them. The password hash is never included. Removed people
 * are still listed (removed: true), so old tasks and messages can show their name; the app
 * leaves them out of team lists and pickers.
 *
 * canWork (directory and project members only): whether their workspace role may work in the
 * projects they're on, per the role permission matrix, so pickers offer only people who can be
 * given work (the matrix itself is for admins and member managers only).
 */
public record UserResponse(String id, String name, String initials, String email, String title, String avatarColor,
        String role, boolean active, boolean removed, @JsonInclude(JsonInclude.Include.NON_NULL) Boolean canWork) {

    /** Everything, email included: for the person themselves (session) and for admins. */
    public static UserResponse from(User user) {
        return of(user, true);
    }

    /**
     * The workspace directory entry others see: no email (data minimisation; nothing in the app
     * needs someone else's email except the admins' Team & roles page, which has its own API).
     */
    public static UserResponse publicProfile(User user) {
        return of(user, false);
    }

    /** With the email when {@code withEmail}, e.g. for yourself or when the reader has users.view. */
    public static UserResponse of(User user, boolean withEmail) {
        return new UserResponse(user.getId(), user.getName(), user.getInitials(), withEmail ? user.getEmail() : null,
                user.getTitle(), user.getAvatarColor(), user.getRole().value(), user.isActive(), user.isRemoved(), null);
    }

    /** The same, saying whether their role may work in their projects. */
    public UserResponse withCanWork(boolean works) {
        return new UserResponse(id, name, initials, email, title, avatarColor, role, active, removed, works);
    }
}
