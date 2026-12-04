-- Meeting-to-task linking: the tasks, stories and bugs a meeting is about (bugs are tasks too, with
-- bug_details), so a meeting shows its related work and a task shows its meetings. Additive: a new
-- table only.
--
-- meeting_work_items   one row per link; the primary key keeps a task from being linked to the same
--                      meeting twice. Unlinking deletes the row and nothing else. Rows go with their
--                      meeting or task (neither is deleted by the app today; unlike the task's own
--                      records, which block deleting it, a link is only a pointer, so it goes too);
--                      linked_by is who linked it.

CREATE TABLE meeting_work_items (
  meeting_id  VARCHAR(40)  NOT NULL,
  task_id     VARCHAR(40)  NOT NULL,
  linked_by   VARCHAR(40)  NOT NULL,
  linked_at   DATETIME(3)  NOT NULL,
  PRIMARY KEY (meeting_id, task_id),
  -- A task's meetings ("Related meetings" on the task and the bug).
  KEY idx_meeting_work_items_task (task_id),
  CONSTRAINT fk_meeting_work_items_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id) ON DELETE CASCADE,
  CONSTRAINT fk_meeting_work_items_task FOREIGN KEY (task_id) REFERENCES tasks (id) ON DELETE CASCADE,
  CONSTRAINT fk_meeting_work_items_user FOREIGN KEY (linked_by) REFERENCES users (id)
);
