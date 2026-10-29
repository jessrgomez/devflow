package com.devflow.auth;

import com.devflow.user.User;
import java.time.Instant;
import org.springframework.security.core.Authentication;

/**
 * Whether a signed-in session still belongs to a usable account: the account
 * exists, is active and not removed, has a password, and the password wasn't
 * changed after the session started. Checked on every request (ActiveAccountFilter) and for open
 * live connections when an account changes (LiveConnections).
 */
public final class SessionCheck {

    private SessionCheck() {
    }

    public static boolean isStillValid(User account, Authentication session) {
        if (account == null || !account.isActive() || account.isRemoved() || account.getPasswordHash() == null) {
            return false;
        }
        Instant passwordChangedAt = account.getPasswordChangedAt();
        if (passwordChangedAt == null) {
            return true;
        }
        return session.getDetails() instanceof LoginDetails details
                && !details.signedInAt().isBefore(passwordChangedAt);
    }
}
