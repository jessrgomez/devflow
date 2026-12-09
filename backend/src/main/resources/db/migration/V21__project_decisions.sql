-- Project Decision Log: every decision a project made, in one place, so none is lost in the minutes of
-- one meeting. An entry is recorded by hand, or comes from published Minutes of Meeting (each decision
-- in a published revision gets an entry; one a later revision removes is marked withdrawn). Nothing is
-- ever deleted: a decision that no longer holds is superseded (by the decision that replaced it) or
-- reversed (with the reason). Additive: two new tables, no change to existing ones.
--
-- project_decisions             one row per decision. number: #1, #2... per project (numbered while the
--                               project's row is locked). source: manual or minutes; a minutes entry's
--                               text and date are the minutes' own (minutes_id, the revision it first
--                               appeared in, the meeting and the date it met). decider_ids: who decided
--                               (JSON list of user ids; the attendees, for minutes). status: active,
--                               superseded (superseded_by: the decision that replaced it), reversed
--                               (status_reason: why), withdrawn (minutes only: removed in a revision).
--                               version guards concurrent edits (If-Match).
-- project_decision_links        the tasks, stories and bugs of the same project a decision concerns.

CREATE TABLE project_decisions (
  id                  VARCHAR(40)    NOT NULL,
  project_id          VARCHAR(40)    NOT NULL,
  number              INT            NOT NULL,
  title               VARCHAR(1000)  NOT NULL,
  rationale           VARCHAR(4000)  NOT NULL DEFAULT '',
  decided_on          DATE           NOT NULL,
  decider_ids         JSON           NOT NULL,
  source              VARCHAR(10)    NOT NULL,
  meeting_id          VARCHAR(40)    NULL,
  occurrence_date     DATE           NULL,
  minutes_id          VARCHAR(40)    NULL,
  minutes_revision    INT            NULL,
  status              VARCHAR(12)    NOT NULL DEFAULT 'active',
  status_reason       VARCHAR(1000)  NOT NULL DEFAULT '',
  superseded_by       VARCHAR(40)    NULL,
  status_changed_by   VARCHAR(40)    NULL,
  status_changed_at   DATETIME(3)    NULL,
  recorded_by         VARCHAR(40)    NOT NULL,
  recorded_at         DATETIME(3)    NOT NULL,
  updated_by          VARCHAR(40)    NOT NULL,
  updated_at          DATETIME(3)    NOT NULL,
  version             BIGINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_project_decisions_number (project_id, number),
  KEY idx_project_decisions_date (project_id, decided_on),
  KEY idx_project_decisions_minutes (minutes_id),
  KEY idx_project_decisions_meeting (meeting_id),
  CONSTRAINT fk_project_decisions_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
  CONSTRAINT fk_project_decisions_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id) ON DELETE SET NULL,
  CONSTRAINT fk_project_decisions_minutes FOREIGN KEY (minutes_id) REFERENCES meeting_minutes (id) ON DELETE SET NULL,
  CONSTRAINT fk_project_decisions_superseded FOREIGN KEY (superseded_by) REFERENCES project_decisions (id),
  CONSTRAINT fk_project_decisions_recorder FOREIGN KEY (recorded_by) REFERENCES users (id),
  CONSTRAINT chk_project_decisions_source CHECK (source IN ('manual', 'minutes')),
  CONSTRAINT chk_project_decisions_status CHECK (status IN ('active', 'superseded', 'reversed', 'withdrawn')),
  CONSTRAINT chk_project_decisions_withdrawn CHECK (status <> 'withdrawn' OR source = 'minutes')
);

CREATE TABLE project_decision_links (
  decision_id  VARCHAR(40)  NOT NULL,
  task_id      VARCHAR(40)  NOT NULL,
  PRIMARY KEY (decision_id, task_id),
  KEY idx_project_decision_links_task (task_id),
  CONSTRAINT fk_project_decision_links_decision FOREIGN KEY (decision_id) REFERENCES project_decisions (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_project_decision_links_task FOREIGN KEY (task_id) REFERENCES tasks (id) ON DELETE CASCADE
);
