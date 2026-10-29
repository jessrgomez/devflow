package com.devflow.user;

/**
 * A person as the frontend sees them. The password hash is never included. Removed people
 * are still listed (removed: true), so old tasks and messages can show their name; the app
 * leaves them out of team lists and pickers.
 */
public record UserResponse(String id, String name, String initials, String email, String title, String avatarColor,
        String role, boolean active, boolean removed) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getName(), user.getInitials(), user.getEmail(), user.getTitle(),
                user.getAvatarColor(), user.getRole().value(), user.isActive(), user.isRemoved());
    }
}
