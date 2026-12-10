-- Meeting history: each meeting shows what happened to it (scheduled, changed, minutes, files, linked
-- work, workflow entries, decisions...), from the project's activity feed. Additive: one new column.
--
-- activity.meeting_id   the meeting an entry is about (NULL: not about one meeting). No foreign key:
--                       meetings are cancelled, never deleted, and the feed never depends on it.
--
-- Entries recorded before this column existed name the meeting by its title only (the target, at most
-- 60 characters). They're linked when that's certain enough: a "meeting" entry whose target is exactly
-- the title of one meeting of the project (no other meeting there has that title) and that came after
-- the meeting was scheduled. Others (a renamed meeting's older entries, entries naming a task or a
-- decision) stay in the project's feed only.

ALTER TABLE activity
  ADD COLUMN meeting_id VARCHAR(40) NULL,
  ADD KEY idx_activity_meeting (meeting_id, created_at);

UPDATE activity a
  JOIN meetings m ON m.project_id = a.project_id AND m.title = a.target AND a.created_at >= m.created_at
  JOIN (SELECT project_id, title FROM meetings GROUP BY project_id, title HAVING COUNT(*) = 1) unique_title
    ON unique_title.project_id = m.project_id AND unique_title.title = m.title
SET a.meeting_id = m.id
WHERE a.type = 'meeting' AND a.meeting_id IS NULL;
