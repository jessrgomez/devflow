-- Permission restrictions on a membership (see ProjectPermissions.java): project permission keys,
-- comma-separated (e.g. "tasks.assign,releases.deploy"), that this member does NOT get in this
-- project even though their roles would give them. NULL means none. A restriction only takes
-- permissions away, never adds any, and can't take away projects.view (remove the member instead).

ALTER TABLE project_members
  ADD COLUMN restrictions VARCHAR(500) NULL AFTER project_role;
