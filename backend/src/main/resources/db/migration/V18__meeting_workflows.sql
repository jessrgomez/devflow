-- Developer & QA meeting workflows: Daily Standup, Bug Review and Sprint Review, as types of the
-- existing meetings (same scheduling, invitations, agenda, links and reminders). Additive: two new
-- columns with defaults, new tables, new permission rows; nothing existing changes for anyone.
--
-- meetings.meeting_type       general (every meeting so far), standup, bug_review or sprint_review
-- meetings.sprint_id          the sprint a Sprint Review is about (an existing sprint of its project)
-- standup_updates             one per person per standup day (a weekday standup gets new updates each
--                             day): yesterday, today, notes on dependencies, "I need help"
-- standup_update_tasks        the real tasks an update names: completed, or planned for today (the
--                             tasks themselves never change because of it)
-- standup_blockers            a blocker reported in a standup, until someone records how it was resolved:
--                             the task or bug it's about, who's responsible, a follow-up date
-- bug_review_decisions        one decision per bug per Bug Review (the bugs under review are the bugs
--                             linked to the meeting, meeting_work_items): proposed by a participant,
--                             approved by someone who may triage bugs, applied to the bug only on request
--                             through the bug's own rules
-- sprint_review_assessments   release readiness assessments of a Sprint Review, every one kept (the
--                             newest is the current one); never changes a release or a deployment
--
-- Rows go with their meeting (meetings are cancelled, never deleted, so they stay); links to tasks go
-- with the task, like meeting_work_items. Timestamps are UTC.

-- One statement, so the table is rebuilt once (the new columns alone would be instant).
ALTER TABLE meetings
  ADD COLUMN meeting_type VARCHAR(20) NOT NULL DEFAULT 'general',
  ADD COLUMN sprint_id VARCHAR(40) NULL,
  ADD CONSTRAINT fk_meetings_sprint FOREIGN KEY (sprint_id) REFERENCES sprints (id),
  ADD CONSTRAINT chk_meetings_type CHECK (meeting_type IN ('general', 'standup', 'bug_review', 'sprint_review'));

-- The Sprint Review's "completed on" dates: when each task was last moved to Done (activity type
-- 'completed', the task's key as the target). Added online.
ALTER TABLE activity ADD KEY idx_activity_type_target (project_id, type, target, created_at);

CREATE TABLE standup_updates (
  id               VARCHAR(40)   NOT NULL,
  meeting_id       VARCHAR(40)   NOT NULL,
  -- The standup's day, in the meeting's own time zone.
  occurrence_date  DATE          NOT NULL,
  user_id          VARCHAR(40)   NOT NULL,
  yesterday        VARCHAR(2000) NOT NULL DEFAULT '',
  today            VARCHAR(2000) NOT NULL DEFAULT '',
  -- Dependencies and anything else about what's in the way (the blockers themselves: standup_blockers).
  notes            VARCHAR(2000) NOT NULL DEFAULT '',
  needs_help       BOOLEAN       NOT NULL DEFAULT FALSE,
  submitted_at     DATETIME(3)   NOT NULL,
  updated_at       DATETIME(3)   NOT NULL,
  version          BIGINT        NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  -- One update per person per standup day.
  UNIQUE KEY uk_standup_updates_person_day (meeting_id, occurrence_date, user_id),
  KEY idx_standup_updates_user (user_id),
  CONSTRAINT fk_standup_updates_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id) ON DELETE CASCADE,
  CONSTRAINT fk_standup_updates_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE standup_update_tasks (
  update_id  VARCHAR(40) NOT NULL,
  -- completed (yesterday) or today (planned)
  kind       VARCHAR(10) NOT NULL,
  task_id    VARCHAR(40) NOT NULL,
  PRIMARY KEY (update_id, kind, task_id),
  KEY idx_standup_update_tasks_task (task_id),
  CONSTRAINT fk_standup_update_tasks_update FOREIGN KEY (update_id) REFERENCES standup_updates (id) ON DELETE CASCADE,
  CONSTRAINT fk_standup_update_tasks_task FOREIGN KEY (task_id) REFERENCES tasks (id) ON DELETE CASCADE,
  CONSTRAINT chk_standup_update_tasks_kind CHECK (kind IN ('completed', 'today'))
);

CREATE TABLE standup_blockers (
  id               VARCHAR(40)   NOT NULL,
  meeting_id       VARCHAR(40)   NOT NULL,
  -- The standup day it was reported on.
  occurrence_date  DATE          NOT NULL,
  reported_by      VARCHAR(40)   NOT NULL,
  description      VARCHAR(1000) NOT NULL,
  -- The task, story or bug it's about (optional).
  task_id          VARCHAR(40)   NULL,
  responsible_id   VARCHAR(40)   NULL,
  follow_up_date   DATE          NULL,
  resolution       VARCHAR(1000) NOT NULL DEFAULT '',
  resolved_by      VARCHAR(40)   NULL,
  resolved_at      DATETIME(3)   NULL,
  created_at       DATETIME(3)   NOT NULL,
  updated_at       DATETIME(3)   NOT NULL,
  version          BIGINT        NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  KEY idx_standup_blockers_meeting (meeting_id, resolved_at),
  -- A task's open blockers (the Sprint Review's blocked tasks).
  KEY idx_standup_blockers_task (task_id, resolved_at),
  CONSTRAINT fk_standup_blockers_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id) ON DELETE CASCADE,
  CONSTRAINT fk_standup_blockers_reporter FOREIGN KEY (reported_by) REFERENCES users (id),
  CONSTRAINT fk_standup_blockers_task FOREIGN KEY (task_id) REFERENCES tasks (id) ON DELETE SET NULL,
  CONSTRAINT fk_standup_blockers_responsible FOREIGN KEY (responsible_id) REFERENCES users (id),
  CONSTRAINT fk_standup_blockers_resolver FOREIGN KEY (resolved_by) REFERENCES users (id)
);

CREATE TABLE bug_review_decisions (
  id                    VARCHAR(40)   NOT NULL,
  meeting_id            VARCHAR(40)   NOT NULL,
  task_id               VARCHAR(40)   NOT NULL,
  -- confirmed, duplicate, cannot_reproduce, expected_behavior, needs_investigation,
  -- ready_for_development, deferred, rejected: review decisions, not bug statuses
  decision              VARCHAR(30)   NOT NULL,
  discussion            VARCHAR(2000) NOT NULL DEFAULT '',
  follow_up             VARCHAR(1000) NOT NULL DEFAULT '',
  -- What the review proposes for the bug (NULL: no change proposed).
  proposed_severity     VARCHAR(10)   NULL,
  proposed_priority     VARCHAR(10)   NULL,
  proposed_assignee_id  VARCHAR(40)   NULL,
  target_date           DATE          NULL,
  -- proposed or approved
  status                VARCHAR(10)   NOT NULL,
  proposed_by           VARCHAR(40)   NOT NULL,
  proposed_at           DATETIME(3)   NOT NULL,
  updated_at            DATETIME(3)   NOT NULL,
  approved_by           VARCHAR(40)   NULL,
  approved_at           DATETIME(3)   NULL,
  -- Set when the proposed changes were made to the bug (through the bug's own rules).
  applied_by            VARCHAR(40)   NULL,
  applied_at            DATETIME(3)   NULL,
  version               BIGINT        NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_bug_review_decisions (meeting_id, task_id),
  KEY idx_bug_review_decisions_task (task_id),
  CONSTRAINT fk_bug_review_decisions_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id) ON DELETE CASCADE,
  CONSTRAINT fk_bug_review_decisions_task FOREIGN KEY (task_id) REFERENCES tasks (id) ON DELETE CASCADE,
  CONSTRAINT fk_bug_review_decisions_assignee FOREIGN KEY (proposed_assignee_id) REFERENCES users (id),
  CONSTRAINT fk_bug_review_decisions_proposer FOREIGN KEY (proposed_by) REFERENCES users (id),
  CONSTRAINT fk_bug_review_decisions_approver FOREIGN KEY (approved_by) REFERENCES users (id),
  CONSTRAINT fk_bug_review_decisions_applier FOREIGN KEY (applied_by) REFERENCES users (id),
  CONSTRAINT chk_bug_review_decisions_status CHECK (status IN ('proposed', 'approved'))
);

CREATE TABLE sprint_review_assessments (
  id                VARCHAR(40)   NOT NULL,
  meeting_id        VARCHAR(40)   NOT NULL,
  sprint_id         VARCHAR(40)   NOT NULL,
  -- ready, ready_with_known_issues, not_ready or pending_review
  result            VARCHAR(30)   NOT NULL,
  development_notes VARCHAR(1000) NOT NULL DEFAULT '',
  qa_notes          VARCHAR(1000) NOT NULL DEFAULT '',
  bug_notes         VARCHAR(1000) NOT NULL DEFAULT '',
  blocker_notes     VARCHAR(1000) NOT NULL DEFAULT '',
  deployment_notes  VARCHAR(1000) NOT NULL DEFAULT '',
  -- Why this result.
  justification     VARCHAR(2000) NOT NULL,
  concerns          VARCHAR(2000) NOT NULL DEFAULT '',
  assessed_by       VARCHAR(40)   NOT NULL,
  assessed_at       DATETIME(3)   NOT NULL,
  approved_by       VARCHAR(40)   NULL,
  approved_at       DATETIME(3)   NULL,
  approval_notes    VARCHAR(1000) NOT NULL DEFAULT '',
  PRIMARY KEY (id),
  KEY idx_sprint_review_assessments_meeting (meeting_id, assessed_at),
  CONSTRAINT fk_sprint_review_assessments_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id) ON DELETE CASCADE,
  CONSTRAINT fk_sprint_review_assessments_sprint FOREIGN KEY (sprint_id) REFERENCES sprints (id),
  CONSTRAINT fk_sprint_review_assessments_assessor FOREIGN KEY (assessed_by) REFERENCES users (id),
  CONSTRAINT fk_sprint_review_assessments_approver FOREIGN KEY (approved_by) REFERENCES users (id)
);

-- The new permission (RoleGrants.defaults(), checked by PermissionMatrixIT): taking part in meetings
-- (your own standup update, proposing bug review decisions) for whoever works in the project; not
-- viewers. Project roles add nothing of their own.
INSERT INTO role_permissions (scope, role, permission) VALUES
  ('project', 'admin', 'meetings.participate'),
  ('project', 'manager', 'meetings.participate'),
  ('project', 'member', 'meetings.participate');
