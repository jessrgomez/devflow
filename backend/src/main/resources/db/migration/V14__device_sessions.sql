-- Sign-ins of the Android app (DeviceSessions). The app can't use the browser's session cookie, so
-- signing in on a phone gives it two tokens instead: a short-lived access token sent with every
-- request (Authorization: Bearer) and a refresh token that gets new ones. Only SHA-256 hashes of
-- the tokens are stored; the tokens themselves exist only on the phone.
-- New tables only: nothing existing is changed. Rows are deleted 30 days after they stop working.

CREATE TABLE device_sessions (
  id                     VARCHAR(40)   NOT NULL,
  user_id                VARCHAR(40)   NOT NULL,
  -- Shown to the person later ("Pixel 8"): what the app sent, cut to 100 characters.
  device_name            VARCHAR(100)  NOT NULL,
  access_token_hash      CHAR(64)      NOT NULL,
  access_expires_at      DATETIME(3)   NOT NULL,
  refresh_token_hash     CHAR(64)      NOT NULL,
  -- The refresh token this one replaced: sent again, it means the token was copied (or an answer
  -- was lost on a bad connection, see DeviceSessions.RETRY_WINDOW).
  previous_refresh_hash  CHAR(64)      NULL,
  -- When the password was last checked on this phone: sign-in, or changing it here. Older than
  -- the account's last password change means signed out (SessionCheck), like browser sessions.
  authenticated_at       DATETIME(3)   NOT NULL,
  created_at             DATETIME(3)   NOT NULL,
  -- Last time the phone got new tokens; unused for 7 days means signed out.
  refreshed_at           DATETIME(3)   NOT NULL,
  -- 30 days after signing in, whatever happens: sign in again.
  expires_at             DATETIME(3)   NOT NULL,
  revoked_at             DATETIME(3)   NULL,
  -- signed_out | password_changed | password_reset | deactivated | removed | refresh_reused |
  -- expired | other_devices_signed_out | account_unusable | too_many_phones
  revoked_reason         VARCHAR(30)   NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_device_sessions_access (access_token_hash),
  UNIQUE KEY uk_device_sessions_refresh (refresh_token_hash),
  KEY idx_device_sessions_previous (previous_refresh_hash),
  KEY idx_device_sessions_user (user_id),
  CONSTRAINT fk_device_sessions_user FOREIGN KEY (user_id) REFERENCES users (id)
);

-- Every refresh token a phone had before its current one (hashes only). Any of them used again means
-- someone has a copy, and the phone is signed out (refresh_reused). Deleted with their sign-in.
CREATE TABLE device_session_old_tokens (
  token_hash  CHAR(64)     NOT NULL,
  session_id  VARCHAR(40)  NOT NULL,
  PRIMARY KEY (token_hash),
  KEY idx_device_session_old_tokens_session (session_id),
  CONSTRAINT fk_device_session_old_tokens_session FOREIGN KEY (session_id) REFERENCES device_sessions (id)
    ON DELETE CASCADE
);
