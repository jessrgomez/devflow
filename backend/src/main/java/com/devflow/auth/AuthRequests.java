package com.devflow.auth;

/** Request bodies of the /api/auth endpoints. */
public final class AuthRequests {

    private AuthRequests() {
    }

    public record Login(String email, String password) {
    }

    public record PasswordChange(String currentPassword, String newPassword) {
    }
}
