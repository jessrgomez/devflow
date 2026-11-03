-- Settings (step 4d). Only adds tables: nothing existing changes.
--
-- notification_preferences: which notifications each person wants. No row means every kind is on
-- (people keep getting what they got before this migration).
-- workspace_settings: one row (id 1) of workspace-wide settings, changed by admins (settings.manage_system).

CREATE TABLE notification_preferences (
  user_id      VARCHAR(40) NOT NULL,
  assigned     BOOLEAN     NOT NULL DEFAULT TRUE,
  mentions     BOOLEAN     NOT NULL DEFAULT TRUE,
  discussions  BOOLEAN     NOT NULL DEFAULT TRUE,
  bug_updates  BOOLEAN     NOT NULL DEFAULT TRUE,
  PRIMARY KEY (user_id),
  CONSTRAINT fk_notification_preferences_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE TABLE workspace_settings (
  id                       INT         NOT NULL,
  workspace_name           VARCHAR(60) NOT NULL,
  session_timeout_minutes  INT         NOT NULL,
  updated_at               DATETIME(3) NULL,
  PRIMARY KEY (id)
);

-- 8 hours, the session timeout the API used until now.
INSERT INTO workspace_settings (id, workspace_name, session_timeout_minutes) VALUES (1, 'DevFlow', 480);
