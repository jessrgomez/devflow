-- Minutes of Meeting: what was discussed and decided at a meeting, and who does what next, written in
-- DevFlow or uploaded as a document. Part of the meeting: minutes belong to one date of a meeting (a
-- repeating meeting has minutes for each date it met). Additive: two columns on meeting_attachments
-- and three new tables.
--
-- meeting_attachments.category       'file' (the meeting's Attachments) or 'minutes' (an uploaded
--                                    minutes document, listed with the minutes instead), with the
--                                    occurrence_date it records (always set for minutes). The same file
--                                    can be both an attachment and a minutes document: the "attached
--                                    once" key is now per category.
-- meeting_minutes                    one row per meeting date. status: draft (never published),
--                                    published (revision 1 out), revised (revision 2 or later out),
--                                    archived (read-only). revision is the latest published
--                                    revision (0: none yet). draft is the working copy (JSON, see
--                                    MinutesContent) while it's being written or revised: NULL when a
--                                    published version has no revision in progress. version guards
--                                    concurrent saves (If-Match).
-- meeting_minutes_revisions          every published version, as published (JSON), never changed:
--                                    the revision history.
-- meeting_minutes_action_items       the action items of the latest published revision, with their
--                                    progress: an item's status can change after publishing without a
--                                    new revision (its owner or an editor), and task_id links it to
--                                    the DevFlow task that tracks it (kept NULL when that task goes).

ALTER TABLE meeting_attachments
  ADD COLUMN category VARCHAR(10) NOT NULL DEFAULT 'file',
  ADD COLUMN occurrence_date DATE NULL,
  DROP INDEX uk_meeting_attachments_content,
  ADD UNIQUE KEY uk_meeting_attachments_content (meeting_id, category, content_sha256),
  ADD CONSTRAINT chk_meeting_attachments_category CHECK (category IN ('file', 'minutes')),
  ADD CONSTRAINT chk_meeting_attachments_minutes_date CHECK (category = 'file' OR occurrence_date IS NOT NULL);

CREATE TABLE meeting_minutes (
  id               VARCHAR(40)  NOT NULL,
  meeting_id       VARCHAR(40)  NOT NULL,
  occurrence_date  DATE         NOT NULL,
  status           VARCHAR(10)  NOT NULL,
  revision         INT          NOT NULL DEFAULT 0,
  draft            JSON         NULL,
  created_by       VARCHAR(40)  NOT NULL,
  created_at       DATETIME(3)  NOT NULL,
  updated_by       VARCHAR(40)  NOT NULL,
  updated_at       DATETIME(3)  NOT NULL,
  published_by     VARCHAR(40)  NULL,
  published_at     DATETIME(3)  NULL,
  archived_by      VARCHAR(40)  NULL,
  archived_at      DATETIME(3)  NULL,
  version          BIGINT       NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_meeting_minutes_date (meeting_id, occurrence_date),
  CONSTRAINT fk_meeting_minutes_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id) ON DELETE CASCADE,
  CONSTRAINT fk_meeting_minutes_creator FOREIGN KEY (created_by) REFERENCES users (id),
  CONSTRAINT chk_meeting_minutes_status CHECK (status IN ('draft', 'published', 'revised', 'archived'))
);

CREATE TABLE meeting_minutes_revisions (
  minutes_id    VARCHAR(40)  NOT NULL,
  revision      INT          NOT NULL,
  content       JSON         NOT NULL,
  published_by  VARCHAR(40)  NOT NULL,
  published_at  DATETIME(3)  NOT NULL,
  PRIMARY KEY (minutes_id, revision),
  CONSTRAINT fk_meeting_minutes_revisions FOREIGN KEY (minutes_id) REFERENCES meeting_minutes (id) ON DELETE CASCADE,
  CONSTRAINT fk_meeting_minutes_revisions_user FOREIGN KEY (published_by) REFERENCES users (id)
);

CREATE TABLE meeting_minutes_action_items (
  id                 VARCHAR(40)   NOT NULL,
  minutes_id         VARCHAR(40)   NOT NULL,
  position           INT           NOT NULL,
  title              VARCHAR(200)  NOT NULL,
  owner_id           VARCHAR(40)   NULL,
  due_date           DATE          NULL,
  status             VARCHAR(15)   NOT NULL,
  task_id            VARCHAR(40)   NULL,
  status_updated_by  VARCHAR(40)   NULL,
  status_updated_at  DATETIME(3)   NULL,
  PRIMARY KEY (id),
  KEY idx_meeting_minutes_action_items (minutes_id, position),
  -- "My action items" and the task's own page can find them.
  KEY idx_meeting_minutes_action_items_owner (owner_id, status),
  KEY idx_meeting_minutes_action_items_task (task_id),
  CONSTRAINT fk_meeting_minutes_action_items FOREIGN KEY (minutes_id) REFERENCES meeting_minutes (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_meeting_minutes_action_items_task FOREIGN KEY (task_id) REFERENCES tasks (id) ON DELETE SET NULL,
  CONSTRAINT chk_meeting_minutes_action_items_status CHECK (status IN ('open', 'in_progress', 'done', 'cancelled'))
);
