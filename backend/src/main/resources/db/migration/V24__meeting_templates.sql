-- Meeting templates: a project's saved meeting setups (kind, title, description, agenda, length, repeat,
-- usual start time and time zone, who's invited, link) to schedule a meeting from. Additive: one new table.
--
-- A meeting scheduled from a template is an ordinary meeting: it keeps no link to it, so editing or
-- deleting a template never changes a meeting. The rules (MeetingTemplateService) are the meeting form's,
-- plus: a name unique in the project (the collation ignores case), what it's for, and an optional start
-- time (start_time, in time_zone). A Sprint Review template names no sprint: it's chosen when scheduling.
--
-- agenda_items  [{ title, description, durationMinutes }], up to 20, as a meeting's agenda.
-- attendee_ids  the people invited when all_members is FALSE (project members when saved; scheduling
--               leaves out the ones who have left the project since).

CREATE TABLE meeting_templates (
  id                VARCHAR(40)   NOT NULL,
  project_id        VARCHAR(40)   NOT NULL,
  name              VARCHAR(80)   NOT NULL,
  purpose           VARCHAR(500)  NOT NULL DEFAULT '',
  meeting_type      VARCHAR(20)   NOT NULL,
  title             VARCHAR(80)   NOT NULL,
  agenda            VARCHAR(2000) NOT NULL DEFAULT '',
  agenda_items      JSON          NOT NULL,
  duration_minutes  INT           NOT NULL,
  repeat_rule       VARCHAR(10)   NOT NULL,
  start_time        TIME          NULL,
  time_zone         VARCHAR(64)   NOT NULL,
  all_members       BOOLEAN       NOT NULL,
  attendee_ids      JSON          NOT NULL,
  url               VARCHAR(2048) NULL,
  created_by        VARCHAR(40)   NOT NULL,
  created_at        DATETIME(3)   NOT NULL,
  updated_by        VARCHAR(40)   NOT NULL,
  updated_at        DATETIME(3)   NOT NULL,
  version           BIGINT        NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_meeting_templates_name (project_id, name),
  CONSTRAINT fk_meeting_templates_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT chk_meeting_templates_type CHECK (meeting_type IN ('general', 'standup', 'bug_review', 'sprint_review')),
  CONSTRAINT chk_meeting_templates_repeat CHECK (repeat_rule IN ('none', 'weekdays', 'weekly')),
  CONSTRAINT chk_meeting_templates_duration CHECK (duration_minutes BETWEEN 5 AND 480)
);
