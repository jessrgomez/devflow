-- Dev → QA handoffs (Delivery tracking): what the developer tells QA before a story or task is
-- tested: what changed, how to test it, where (an environment) and anything else. One per task,
-- replaced when it is written again (after QA sends the task back, say). Bugs don't have one:
-- they carry their own steps to reproduce and expected result.
-- Additive: one new table, nothing existing is changed. Written as V15 on the delivery branch, before
-- the meeting migrations (V15-V24) took those numbers; renumbered to V25 when it joined main.
--
-- environment   development | staging | uat, or NULL (not said). Production isn't where QA tests;
--               the CHECK matches HandoffValidator.ENVIRONMENTS.

CREATE TABLE task_handoffs (
  task_id        VARCHAR(40)   NOT NULL,
  project_id     VARCHAR(40)   NOT NULL,
  what_changed   VARCHAR(2000) NOT NULL,
  how_to_test    VARCHAR(2000) NOT NULL,
  environment    VARCHAR(12)   NULL,
  notes          VARCHAR(1000) NOT NULL DEFAULT '',
  written_by_id  VARCHAR(40)   NOT NULL,
  written_at     DATETIME(3)   NOT NULL,
  PRIMARY KEY (task_id),
  KEY idx_task_handoffs_project (project_id),
  CONSTRAINT fk_task_handoffs_task FOREIGN KEY (task_id) REFERENCES tasks (id),
  CONSTRAINT fk_task_handoffs_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT fk_task_handoffs_written_by FOREIGN KEY (written_by_id) REFERENCES users (id),
  CONSTRAINT chk_task_handoffs_environment
    CHECK (environment IS NULL OR environment IN ('development', 'staging', 'uat'))
);
