package com.devflow.auth;

import com.devflow.common.FieldErrors;
import java.nio.charset.StandardCharsets;

/**
 * Rules for a new password. Length matters most (NIST SP 800-63B), so there
 * are no "one capital, one symbol" rules. BCrypt only reads the first 72 bytes,
 * hence the upper limit. Mirrored in the frontend's src/utils/passwordRules.js.
 */
public final class PasswordRules {

    public static final int MIN_LENGTH = 10;
    public static final int MAX_LENGTH = 64;
    static final int MAX_BYTES = 72;

    private PasswordRules() {
    }

    /** Adds an error for `field` if the password breaks a rule. */
    public static void check(FieldErrors errors, String field, String password, String email) {
        String value = password == null ? "" : password;
        if (value.isEmpty()) {
            errors.add(field, "Enter a password.");
        } else if (value.codePointCount(0, value.length()) < MIN_LENGTH) {
            errors.add(field, "Use at least " + MIN_LENGTH + " characters.");
        } else if (value.codePointCount(0, value.length()) > MAX_LENGTH || tooManyBytes(value)) {
            errors.add(field, "Use at most " + MAX_LENGTH + " characters.");
        } else if (email != null && value.equalsIgnoreCase(email.trim())) {
            errors.add(field, "Don't use your email address as your password.");
        }
    }

    /** True if BCrypt would ignore part of the password. */
    static boolean tooManyBytes(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES;
    }
}
