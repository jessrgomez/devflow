package com.devflow.user;

public record UserResponse(String id, String name, String initials, String email, String title, String avatarColor) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getName(), user.getInitials(), user.getEmail(), user.getTitle(),
                user.getAvatarColor());
    }
}
