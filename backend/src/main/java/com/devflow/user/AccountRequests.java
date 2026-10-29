package com.devflow.user;

/** Request bodies of the /api/admin/users endpoints. */
public final class AccountRequests {

    private AccountRequests() {
    }

    /** A new account. `password` is a temporary one the admin shares with the person. */
    public record Create(String name, String email, String title, String role, String password) {
    }

    public record PasswordReset(String password) {
    }
}
