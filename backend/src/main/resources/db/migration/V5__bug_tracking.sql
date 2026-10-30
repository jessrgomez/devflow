-- Issues & Bugs: the bug workflow and the details a bug report needs, kept beside the task it belongs to.
--
-- A bug is still a task (tasks.type = 'bug'): it keeps its key (WEB-153), title, description, priority,
-- assignee and reporter there, so the boards, My Tasks, QA Center, releases and search keep working.
-- tasks.status follows the bug's workflow status (the board column), see BugMeta.java.
--
-- bug_details              one row per bug: workflow status, severity, reproduction and the QA tester
-- bug_attachments          files attached to a bug (bytes in bug_attachment_files, like QA evidence)
-- bug_events               the bug's history: who created, edited, attached or moved it, and when. Rows are
--                          only ever added (the audit trail of the bug).

CREATE TABLE bug_details (
  task_id             VARCHAR(40)   NOT NULL,
  status              VARCHAR(20)   NOT NULL,
  severity            VARCHAR(10)   NOT NULL,
  steps_to_reproduce  VARCHAR(4000) NOT NULL DEFAULT '',
  expected_result     VARCHAR(1000) NOT NULL DEFAULT '',
  actual_result       VARCHAR(1000) NOT NULL DEFAULT '',
  environment         VARCHAR(20)   NULL,
  browser_device      VARCHAR(120)  NOT NULL DEFAULT '',
  related_task_id     VARCHAR(40)   NULL,
  qa_tester_id        VARCHAR(40)   NULL,
  reopen_count        INT           NOT NULL DEFAULT 0,
  status_changed_at   DATETIME(3)   NOT NULL,
  closed_at           DATETIME(3)   NULL,
  PRIMARY KEY (task_id),
  KEY idx_bug_details_status (status),
  KEY idx_bug_details_severity (severity),
  CONSTRAINT fk_bug_details_task FOREIGN KEY (task_id) REFERENCES tasks (id),
  CONSTRAINT fk_bug_details_related FOREIGN KEY (related_task_id) REFERENCES tasks (id),
  CONSTRAINT fk_bug_details_qa_tester FOREIGN KEY (qa_tester_id) REFERENCES users (id)
);

CREATE TABLE bug_attachments (
  id              VARCHAR(40)  NOT NULL,
  task_id         VARCHAR(40)  NOT NULL,
  name            VARCHAR(255) NOT NULL,
  content_type    VARCHAR(100) NOT NULL,
  size            BIGINT       NOT NULL,
  uploaded_by_id  VARCHAR(40)  NOT NULL,
  created_at      DATETIME(3)  NOT NULL,
  PRIMARY KEY (id),
  KEY idx_bug_attachments_task (task_id, created_at),
  CONSTRAINT fk_bug_attachments_task FOREIGN KEY (task_id) REFERENCES tasks (id),
  CONSTRAINT fk_bug_attachments_uploader FOREIGN KEY (uploaded_by_id) REFERENCES users (id)
);

-- Kept apart from bug_attachments so loading a bug never loads file contents.
CREATE TABLE bug_attachment_files (
  attachment_id  VARCHAR(40) NOT NULL,
  content        LONGBLOB    NOT NULL,
  PRIMARY KEY (attachment_id),
  CONSTRAINT fk_bug_attachment_files FOREIGN KEY (attachment_id) REFERENCES bug_attachments (id)
);

-- type: created, updated, transition, attachment. actor_id is NULL when nobody is known (bugs that existed
-- before this migration and have no reporter).
CREATE TABLE bug_events (
  id           VARCHAR(40)   NOT NULL,
  task_id      VARCHAR(40)   NOT NULL,
  actor_id     VARCHAR(40)   NULL,
  type         VARCHAR(20)   NOT NULL,
  from_status  VARCHAR(20)   NULL,
  to_status    VARCHAR(20)   NULL,
  summary      VARCHAR(255)  NOT NULL,
  note         VARCHAR(1000) NOT NULL DEFAULT '',
  created_at   DATETIME(3)   NOT NULL,
  PRIMARY KEY (id),
  KEY idx_bug_events_task (task_id, created_at),
  CONSTRAINT fk_bug_events_task FOREIGN KEY (task_id) REFERENCES tasks (id),
  CONSTRAINT fk_bug_events_actor FOREIGN KEY (actor_id) REFERENCES users (id)
);

-- Existing bugs join the workflow where their board column puts them. A bug in review is still being
-- worked on (code review isn't QA); a finished bug is closed. Severity starts from the priority.
-- tasks.status itself is left as it is.
INSERT INTO bug_details (task_id, status, severity, status_changed_at, closed_at)
SELECT id,
       CASE status WHEN 'todo' THEN 'open'
                   WHEN 'in_progress' THEN 'in_progress'
                   WHEN 'in_review' THEN 'in_progress'
                   WHEN 'qa' THEN 'ready_for_qa'
                   ELSE 'closed' END,
       CASE priority WHEN 'critical' THEN 'critical'
                     WHEN 'high' THEN 'major'
                     WHEN 'medium' THEN 'minor'
                     ELSE 'trivial' END,
       updated_at,
       CASE WHEN status = 'done' THEN updated_at END
FROM tasks
WHERE type = 'bug';

INSERT INTO bug_events (id, task_id, actor_id, type, to_status, summary, created_at)
SELECT CONCAT('be-', UUID()), t.id, t.reporter_id, 'created', b.status, 'reported the bug', t.created_at
FROM tasks t
JOIN bug_details b ON b.task_id = t.id;
