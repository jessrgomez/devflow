-- Project roles: what each member does in a project (see ProjectRole.java). A person can have a
-- different role in each project. NULL means a member without a specific role, who keeps the
-- rights members had before project roles existed, so nobody loses access when this runs.
--
-- The system roles (users.role: admin, manager, member, viewer) don't change. A project role never
-- lifts a viewer, a deactivated or a removed account.

ALTER TABLE project_members
  ADD COLUMN project_role VARCHAR(30) NULL AFTER user_id;
