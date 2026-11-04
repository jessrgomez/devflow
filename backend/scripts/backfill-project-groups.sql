-- Gives every existing project its project group (Phase 2). New projects get theirs when they are
-- created; this is only for projects made before V10__project_groups.sql.
--
-- Run it by hand, once approved, on a database that has run V10 (start the backend once first):
--   mysql -h <host> -P <port> -u <user> -p <database> < backend/scripts/backfill-project-groups.sql
-- It is safe to run again: a project that has its group is left alone.
--
-- What it does, per project without a group:
--   1. its public #general channel becomes the group (its messages, read markers and links stay);
--   2. otherwise, a new public #general channel is added as the group, created by the project's first
--      member. No DevFlow Bot message: these projects weren't just created.
-- It changes or deletes no message and no membership. Projects with a *private* #general (the name
-- is taken) are skipped and listed at the end, to be decided by hand.

CREATE TEMPORARY TABLE backfill_has_group AS
  SELECT DISTINCT project_id FROM channels WHERE is_project_group;

-- 1. A public #general becomes the group.
UPDATE channels c
SET c.is_project_group = TRUE
WHERE c.name = 'general'
  AND c.is_private = FALSE
  AND c.project_id NOT IN (SELECT project_id FROM backfill_has_group);

-- 2. No #general at all: add one as the group.
INSERT INTO channels (id, project_id, name, description, is_private, is_project_group, created_by_id, created_at)
SELECT CONCAT('c-', UUID()), p.id, 'general',
       'Project announcements, collaboration and project-related discussions.', FALSE, TRUE,
       COALESCE(
         (SELECT pm.user_id FROM project_members pm WHERE pm.project_id = p.id ORDER BY pm.position LIMIT 1),
         (SELECT u.id FROM users u WHERE u.role = 'admin' AND u.deleted_at IS NULL ORDER BY u.id LIMIT 1)),
       UTC_TIMESTAMP(3)
FROM projects p
WHERE p.id NOT IN (SELECT project_id FROM backfill_has_group)
  AND NOT EXISTS (SELECT 1 FROM channels g WHERE g.project_id = p.id AND g.name = 'general');

DROP TEMPORARY TABLE backfill_has_group;

-- Result: every project and its group. A row with group_channel NULL was skipped (private #general).
SELECT p.project_key, p.name, g.id AS group_channel
FROM projects p
LEFT JOIN channels g ON g.project_id = p.id AND g.is_project_group
ORDER BY p.project_key;
