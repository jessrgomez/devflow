-- DevFlow schema (MySQL 8.4).
--
-- IDs are strings ('t-142', 'p-web', or a prefix plus a UUID for new rows) so
-- the frontend's existing IDs and URLs keep working. Timestamps are UTC with
-- millisecond precision (DATETIME(3)); due and sprint dates are plain DATEs.
-- Status, type and priority columns hold the lowercase keys the frontend uses
-- ('in_progress', 'bug', ...); the allowed values are checked by the services.
-- Text limits match the frontend form rules (src/utils/*Validation.js).

CREATE TABLE users (
  id            VARCHAR(40)  NOT NULL,
  name          VARCHAR(80)  NOT NULL,
  initials      VARCHAR(4)   NOT NULL,
  email         VARCHAR(160) NOT NULL,
  title         VARCHAR(80)  NOT NULL DEFAULT '',
  avatar_color  VARCHAR(7)   NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_users_email (email)
);

-- `key` is a reserved word in MySQL, hence project_key.
CREATE TABLE projects (
  id           VARCHAR(40)  NOT NULL,
  project_key  VARCHAR(5)   NOT NULL,
  name         VARCHAR(60)  NOT NULL,
  description  VARCHAR(200) NOT NULL DEFAULT '',
  color        VARCHAR(7)   NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_projects_key (project_key)
);

-- Members in the order they were added (the order the UI lists them).
CREATE TABLE project_members (
  project_id  VARCHAR(40) NOT NULL,
  position    INT         NOT NULL,
  user_id     VARCHAR(40) NOT NULL,
  PRIMARY KEY (project_id, position),
  UNIQUE KEY uk_project_members_user (project_id, user_id),
  CONSTRAINT fk_project_members_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
  CONSTRAINT fk_project_members_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE sprints (
  id          VARCHAR(40)  NOT NULL,
  project_id  VARCHAR(40)  NOT NULL,
  name        VARCHAR(60)  NOT NULL,
  goal        VARCHAR(200) NOT NULL DEFAULT '',
  start_date  DATE         NOT NULL,
  end_date    DATE         NOT NULL,
  PRIMARY KEY (id),
  KEY idx_sprints_project_dates (project_id, start_date),
  CONSTRAINT fk_sprints_project FOREIGN KEY (project_id) REFERENCES projects (id)
);

-- task_key is "<project key>-<task_number>" (WEB-142). Both are stored: the
-- number to find the next one, the key because the UI looks tasks up by it.
CREATE TABLE tasks (
  id            VARCHAR(40)   NOT NULL,
  project_id    VARCHAR(40)   NOT NULL,
  task_number   INT           NOT NULL,
  task_key      VARCHAR(20)   NOT NULL,
  sprint_id     VARCHAR(40)   NULL,
  title         VARCHAR(120)  NOT NULL,
  description   VARCHAR(2000) NOT NULL DEFAULT '',
  type          VARCHAR(10)   NOT NULL,
  status        VARCHAR(20)   NOT NULL,
  priority      VARCHAR(10)   NOT NULL,
  assignee_id   VARCHAR(40)   NULL,
  due_date      DATE          NULL,
  story_points  INT           NULL,
  reporter_id   VARCHAR(40)   NULL,
  created_at    DATETIME(3)   NOT NULL,
  updated_at    DATETIME(3)   NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_tasks_number (project_id, task_number),
  UNIQUE KEY uk_tasks_key (task_key),
  KEY idx_tasks_assignee (assignee_id),
  CONSTRAINT fk_tasks_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT fk_tasks_sprint FOREIGN KEY (sprint_id) REFERENCES sprints (id),
  CONSTRAINT fk_tasks_assignee FOREIGN KEY (assignee_id) REFERENCES users (id),
  CONSTRAINT fk_tasks_reporter FOREIGN KEY (reporter_id) REFERENCES users (id)
);

-- case_key is "TC-<case_number>", unique within a project.
CREATE TABLE test_cases (
  id             VARCHAR(40)   NOT NULL,
  project_id     VARCHAR(40)   NOT NULL,
  case_number    INT           NOT NULL,
  case_key       VARCHAR(20)   NOT NULL,
  suite          VARCHAR(40)   NOT NULL,
  title          VARCHAR(120)  NOT NULL,
  priority       VARCHAR(10)   NOT NULL,
  task_id        VARCHAR(40)   NULL,
  preconditions  VARCHAR(1000) NOT NULL DEFAULT '',
  created_by_id  VARCHAR(40)   NOT NULL,
  created_at     DATETIME(3)   NOT NULL,
  updated_at     DATETIME(3)   NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_test_cases_number (project_id, case_number),
  UNIQUE KEY uk_test_cases_key (project_id, case_key),
  CONSTRAINT fk_test_cases_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT fk_test_cases_task FOREIGN KEY (task_id) REFERENCES tasks (id),
  CONSTRAINT fk_test_cases_created_by FOREIGN KEY (created_by_id) REFERENCES users (id)
);

CREATE TABLE test_case_steps (
  test_case_id  VARCHAR(40)  NOT NULL,
  position      INT          NOT NULL,
  action        VARCHAR(500) NOT NULL,
  expected      VARCHAR(500) NOT NULL,
  PRIMARY KEY (test_case_id, position),
  CONSTRAINT fk_test_case_steps_case FOREIGN KEY (test_case_id) REFERENCES test_cases (id) ON DELETE CASCADE
);

-- A test case's current state is its newest result (highest executed_at).
CREATE TABLE test_results (
  id                   VARCHAR(40)   NOT NULL,
  test_case_id         VARCHAR(40)   NOT NULL,
  project_id           VARCHAR(40)   NOT NULL,
  status               VARCHAR(10)   NOT NULL,
  notes                VARCHAR(2000) NOT NULL DEFAULT '',
  bug_task_id          VARCHAR(40)   NULL,
  retest_of_result_id  VARCHAR(40)   NULL,
  executed_by_id       VARCHAR(40)   NOT NULL,
  executed_at          DATETIME(3)   NOT NULL,
  PRIMARY KEY (id),
  KEY idx_test_results_case (test_case_id, executed_at),
  KEY idx_test_results_project (project_id),
  CONSTRAINT fk_test_results_case FOREIGN KEY (test_case_id) REFERENCES test_cases (id),
  CONSTRAINT fk_test_results_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT fk_test_results_bug FOREIGN KEY (bug_task_id) REFERENCES tasks (id),
  CONSTRAINT fk_test_results_retest_of FOREIGN KEY (retest_of_result_id) REFERENCES test_results (id),
  CONSTRAINT fk_test_results_executed_by FOREIGN KEY (executed_by_id) REFERENCES users (id)
);

-- Evidence on a result: an uploaded file (bytes in evidence_files) or a link (url).
CREATE TABLE evidence (
  id            VARCHAR(40)   NOT NULL,
  result_id     VARCHAR(40)   NOT NULL,
  position      INT           NOT NULL,
  type          VARCHAR(10)   NOT NULL,
  name          VARCHAR(255)  NOT NULL,
  url           VARCHAR(2048) NULL,
  content_type  VARCHAR(100)  NULL,
  size          BIGINT        NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_evidence_position (result_id, position),
  CONSTRAINT fk_evidence_result FOREIGN KEY (result_id) REFERENCES test_results (id) ON DELETE CASCADE
);

-- Kept apart from `evidence` so listing results never loads file contents.
CREATE TABLE evidence_files (
  evidence_id  VARCHAR(40) NOT NULL,
  content      LONGBLOB    NOT NULL,
  PRIMARY KEY (evidence_id),
  CONSTRAINT fk_evidence_files_evidence FOREIGN KEY (evidence_id) REFERENCES evidence (id) ON DELETE CASCADE
);

CREATE TABLE channels (
  id             VARCHAR(40)  NOT NULL,
  project_id     VARCHAR(40)  NOT NULL,
  name           VARCHAR(30)  NOT NULL,
  description    VARCHAR(200) NOT NULL DEFAULT '',
  created_by_id  VARCHAR(40)  NOT NULL,
  created_at     DATETIME(3)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_channels_name (project_id, name),
  CONSTRAINT fk_channels_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT fk_channels_created_by FOREIGN KEY (created_by_id) REFERENCES users (id)
);

-- A conversation is a channel or a ticket discussion (one per task), so
-- conversation_id is a channel id or a task id depending on conversation_type
-- ('channel' | 'ticket'). The chat service checks it exists before writing.
CREATE TABLE messages (
  id                 VARCHAR(40)   NOT NULL,
  project_id         VARCHAR(40)   NOT NULL,
  conversation_type  VARCHAR(10)   NOT NULL,
  conversation_id    VARCHAR(40)   NOT NULL,
  author_id          VARCHAR(40)   NOT NULL,
  body               VARCHAR(2000) NOT NULL,
  created_at         DATETIME(3)   NOT NULL,
  PRIMARY KEY (id),
  KEY idx_messages_conversation (conversation_type, conversation_id, created_at),
  KEY idx_messages_project (project_id),
  CONSTRAINT fk_messages_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT fk_messages_author FOREIGN KEY (author_id) REFERENCES users (id)
);

-- The users a message mentions, in project member order (worked out by the server).
CREATE TABLE message_mentions (
  message_id  VARCHAR(40) NOT NULL,
  position    INT         NOT NULL,
  user_id     VARCHAR(40) NOT NULL,
  PRIMARY KEY (message_id, position),
  KEY idx_message_mentions_user (user_id),
  CONSTRAINT fk_message_mentions_message FOREIGN KEY (message_id) REFERENCES messages (id) ON DELETE CASCADE,
  CONSTRAINT fk_message_mentions_user FOREIGN KEY (user_id) REFERENCES users (id)
);

-- When each user last read each conversation. Later messages by others are unread.
CREATE TABLE read_markers (
  user_id            VARCHAR(40) NOT NULL,
  conversation_type  VARCHAR(10) NOT NULL,
  conversation_id    VARCHAR(40) NOT NULL,
  last_read_at       DATETIME(3) NOT NULL,
  PRIMARY KEY (user_id, conversation_type, conversation_id),
  CONSTRAINT fk_read_markers_user FOREIGN KEY (user_id) REFERENCES users (id)
);

-- Rendered by the UI as "<actor> <action> <target> <detail>", with an optional excerpt.
CREATE TABLE activity (
  id          VARCHAR(40)  NOT NULL,
  project_id  VARCHAR(40)  NOT NULL,
  type        VARCHAR(20)  NOT NULL,
  actor_id    VARCHAR(40)  NOT NULL,
  action      VARCHAR(60)  NOT NULL,
  target      VARCHAR(60)  NOT NULL,
  detail      VARCHAR(255) NULL,
  excerpt     VARCHAR(255) NULL,
  created_at  DATETIME(3)  NOT NULL,
  PRIMARY KEY (id),
  KEY idx_activity_project (project_id, created_at),
  CONSTRAINT fk_activity_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT fk_activity_actor FOREIGN KEY (actor_id) REFERENCES users (id)
);

-- subject_* columns say what a notification opens (all NULL when it opens nothing):
--   message    conversation type and id, channel name or task key, message id
--   task       task key
--   test_case  case key
CREATE TABLE notifications (
  id                         VARCHAR(40)  NOT NULL,
  user_id                    VARCHAR(40)  NOT NULL,
  type                       VARCHAR(20)  NOT NULL,
  project_id                 VARCHAR(40)  NOT NULL,
  actor_id                   VARCHAR(40)  NOT NULL,
  message                    VARCHAR(100) NOT NULL,
  target                     VARCHAR(60)  NOT NULL,
  excerpt                    VARCHAR(255) NOT NULL DEFAULT '',
  is_read                    BOOLEAN      NOT NULL DEFAULT FALSE,
  created_at                 DATETIME(3)  NOT NULL,
  subject_type               VARCHAR(20)  NULL,
  subject_conversation_type  VARCHAR(10)  NULL,
  subject_conversation_id    VARCHAR(40)  NULL,
  subject_channel_name       VARCHAR(30)  NULL,
  subject_task_key           VARCHAR(20)  NULL,
  subject_message_id         VARCHAR(40)  NULL,
  subject_case_key           VARCHAR(20)  NULL,
  PRIMARY KEY (id),
  KEY idx_notifications_user (user_id, created_at),
  CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT fk_notifications_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT fk_notifications_actor FOREIGN KEY (actor_id) REFERENCES users (id)
);
