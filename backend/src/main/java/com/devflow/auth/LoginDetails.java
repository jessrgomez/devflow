package com.devflow.auth;

import java.io.Serializable;
import java.time.Instant;

/**
 * Kept with the session's authentication: when the person signed in. Sessions
 * older than the account's last password change are signed out.
 */
public record LoginDetails(Instant signedInAt) implements Serializable {
}
