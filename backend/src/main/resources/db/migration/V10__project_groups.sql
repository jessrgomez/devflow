-- Phase 2: project groups. Every project has one project group: a public channel, so the people who
-- can read and post in it are exactly the project's members (as for every public channel), and Team
-- Chat shows it under the project's name. At most one per project (uk_channels_project_group).
-- Messages get a kind: 'user' (written by someone) or 'system' (DevFlow Bot, e.g. "Project created").
--
-- Only adds columns and an index: no channel, membership or message is changed. Existing projects
-- get their group from backend/scripts/backfill-project-groups.sql, run by hand once approved.
ALTER TABLE channels
  ADD COLUMN is_project_group BOOLEAN NOT NULL DEFAULT FALSE AFTER is_private;

-- Unique per project among project groups only (other channels index as NULL, which never clashes).
ALTER TABLE channels
  ADD UNIQUE KEY uk_channels_project_group ((IF(is_project_group, project_id, NULL)));

ALTER TABLE messages
  ADD COLUMN kind VARCHAR(10) NOT NULL DEFAULT 'user' AFTER conversation_id;
