package com.devflow.user;

/** A person as the frontend sees them. The password hash is never included. */
public record UserResponse(String id, String name, String initials, String email, String title, String avatarColor,
        String role, boolean active) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getName(), user.getInitials(), user.getEmail(), user.getTitle(),
                user.getAvatarColor(), user.getRole().value(), user.isActive());
    }
}
