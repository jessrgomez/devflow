-- Project calls and meetings. Additive: new columns are nullable or have defaults, new tables only,
-- and nothing existing changes for anyone.
--
-- projects.meeting_url    the project's call link (Google Meet, Teams, Zoom or Jitsi; MeetingLinks)
-- messages.link_url       a link DevFlow Bot's message offers as a button ("Join call")
-- notifications.subject_meeting_id   what a meeting invite or reminder opens
-- notification_preferences.meetings  Settings > Notifications, "Meetings and calls" (on by default)
-- project_calls           who started a call on the project's link, and when (DevFlow can't see
--                         who is in the call; also the per-project limit on starting calls)
-- meetings                scheduled meetings: the first start in UTC plus the creator's IANA time
--                         zone, so a repeating 9:30 standup stays at 9:30 there (MeetingOccurrences)
-- meeting_attendees       the people invited, when the meeting isn't for the whole project
-- meeting_reminders       one row per reminder sent (meeting + occurrence): each is sent once,
--                         even with several servers

ALTER TABLE projects ADD COLUMN meeting_url VARCHAR(2048) NULL;

ALTER TABLE messages ADD COLUMN link_url VARCHAR(2048) NULL;

ALTER TABLE notifications ADD COLUMN subject_meeting_id VARCHAR(40) NULL;

ALTER TABLE notification_preferences ADD COLUMN meetings BOOLEAN NOT NULL DEFAULT TRUE;

CREATE TABLE project_calls (
  id          VARCHAR(40)   NOT NULL,
  project_id  VARCHAR(40)   NOT NULL,
  started_by  VARCHAR(40)   NOT NULL,
  url         VARCHAR(2048) NOT NULL,
  started_at  DATETIME(3)   NOT NULL,
  PRIMARY KEY (id),
  KEY idx_project_calls_project (project_id, started_at),
  CONSTRAINT fk_project_calls_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT fk_project_calls_user FOREIGN KEY (started_by) REFERENCES users (id)
);

CREATE TABLE meetings (
  id                VARCHAR(40)   NOT NULL,
  project_id        VARCHAR(40)   NOT NULL,
  title             VARCHAR(80)   NOT NULL,
  agenda            VARCHAR(2000) NOT NULL DEFAULT '',
  -- The first occurrence, in UTC.
  starts_at         DATETIME(3)   NOT NULL,
  -- Europe/Berlin, Asia/Manila...: the creator's, so repeats keep their local time.
  time_zone         VARCHAR(64)   NOT NULL,
  duration_minutes  INT           NOT NULL,
  -- none, weekdays (Monday to Friday) or weekly
  repeat_rule       VARCHAR(10)   NOT NULL,
  -- TRUE: everyone on the project (as it is at each occurrence); FALSE: meeting_attendees.
  all_members       BOOLEAN       NOT NULL,
  -- NULL: the project's call link.
  url               VARCHAR(2048) NULL,
  created_by        VARCHAR(40)   NOT NULL,
  created_at        DATETIME(3)   NOT NULL,
  updated_at        DATETIME(3)   NOT NULL,
  cancelled_at      DATETIME(3)   NULL,
  cancelled_by      VARCHAR(40)   NULL,
  version           BIGINT        NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  KEY idx_meetings_project (project_id, starts_at),
  KEY idx_meetings_active (cancelled_at, starts_at),
  CONSTRAINT fk_meetings_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT fk_meetings_creator FOREIGN KEY (created_by) REFERENCES users (id),
  CONSTRAINT fk_meetings_canceller FOREIGN KEY (cancelled_by) REFERENCES users (id)
);

CREATE TABLE meeting_attendees (
  meeting_id  VARCHAR(40) NOT NULL,
  position    INT         NOT NULL,
  user_id     VARCHAR(40) NOT NULL,
  PRIMARY KEY (meeting_id, position),
  KEY idx_meeting_attendees_user (user_id),
  CONSTRAINT fk_meeting_attendees_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id) ON DELETE CASCADE,
  CONSTRAINT fk_meeting_attendees_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE meeting_reminders (
  meeting_id     VARCHAR(40) NOT NULL,
  occurrence_at  DATETIME(3) NOT NULL,
  sent_at        DATETIME(3) NOT NULL,
  PRIMARY KEY (meeting_id, occurrence_at),
  CONSTRAINT fk_meeting_reminders_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id) ON DELETE CASCADE
);

-- The new permissions (RoleGrants.defaults(), checked by PermissionMatrixIT): every role sees
-- Meetings and can start a call (viewers too: it changes nothing in the project); whoever works in
-- the project can schedule meetings. Project roles add nothing of their own.
INSERT INTO role_permissions (scope, role, permission) VALUES
  ('project', 'admin', 'meetings.view'),
  ('project', 'admin', 'meetings.start_call'),
  ('project', 'admin', 'meetings.manage'),
  ('project', 'manager', 'meetings.view'),
  ('project', 'manager', 'meetings.start_call'),
  ('project', 'manager', 'meetings.manage'),
  ('project', 'member', 'meetings.view'),
  ('project', 'member', 'meetings.start_call'),
  ('project', 'member', 'meetings.manage'),
  ('project', 'viewer', 'meetings.view'),
  ('project', 'viewer', 'meetings.start_call');
