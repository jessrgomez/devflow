/*
 * Workspace roles and permissions. The API decides who may do what
 * (backend: auth/Role.java, auth/AccessPolicy.java); these mirror it so the UI
 * can show the right buttons and explain why something isn't available.
 */

/** Workspace permission strings sent by GET /api/auth/session (backend: auth/Permission.java). */
export const PERMISSIONS = {
  CREATE_PROJECTS: 'projects.create',
  MANAGE_PROJECTS: 'projects.manage',
  WORK_IN_ANY_PROJECT: 'projects.work_in_any',
  WORK_IN_OWN_PROJECTS: 'projects.work_in_own',
  VIEW_USERS: 'users.view',
  MANAGE_USERS: 'users.manage',
  DEACTIVATE_USERS: 'users.deactivate',
  REMOVE_USERS: 'users.remove',
  RESTORE_USERS: 'users.restore',
  MANAGE_SYSTEM_SETTINGS: 'settings.manage_system',
}

/**
 * What someone may do inside one project (backend: auth/ProjectPermission.java). The API
 * calculates them from the workspace role, membership, project role and restrictions, and sends
 * them per project (GET /api/projects/permissions); the UI only reads them.
 */
export const PROJECT_PERMISSIONS = {
  VIEW: 'projects.view',
  UPDATE_PROJECT: 'projects.update',
  MANAGE_MEMBERS: 'projects.manage_members',
  MANAGE_PROJECT_SETTINGS: 'settings.manage_project',
  CREATE_TASKS: 'tasks.create',
  UPDATE_TASKS: 'tasks.update',
  ASSIGN_TASKS: 'tasks.assign',
  REVIEW_TASKS: 'tasks.review',
  CREATE_BUGS: 'bugs.create',
  UPDATE_BUGS: 'bugs.update',
  ASSIGN_BUGS: 'bugs.assign',
  TRIAGE_BUGS: 'bugs.triage',
  VERIFY_BUGS: 'bugs.verify',
  CLOSE_BUGS: 'bugs.close',
  REOPEN_BUGS: 'bugs.reopen',
  CREATE_TESTS: 'qa.create',
  RUN_QA: 'qa.execute',
  VERIFY_TASKS: 'qa.verify',
  CHAT: 'chat.send',
  MANAGE_CHANNELS: 'chat.manage_channels',
  MANAGE_RELEASES: 'releases.manage',
  DEPLOY: 'releases.deploy',
}

/**
 * The project permissions a restriction can take away (all but seeing the project), grouped as
 * the Members & roles dialog shows them. Labels match the API's messages.
 */
export const RESTRICTABLE_PERMISSIONS = [
  {
    group: 'Project',
    items: [
      { key: 'projects.update', label: 'Edit the project' },
      { key: 'projects.manage_members', label: 'Manage members' },
      { key: 'settings.manage_project', label: 'Edit project settings' },
    ],
  },
  {
    group: 'Tasks',
    items: [
      { key: 'tasks.create', label: 'Create tasks' },
      { key: 'tasks.update', label: 'Edit tasks' },
      { key: 'tasks.assign', label: 'Assign tasks' },
      { key: 'tasks.review', label: 'Review tasks' },
    ],
  },
  {
    group: 'Bugs',
    items: [
      { key: 'bugs.create', label: 'Report bugs' },
      { key: 'bugs.update', label: 'Edit bugs' },
      { key: 'bugs.assign', label: 'Assign bugs' },
      { key: 'bugs.triage', label: 'Triage bugs' },
      { key: 'bugs.verify', label: 'Verify fixes' },
      { key: 'bugs.close', label: 'Close bugs' },
      { key: 'bugs.reopen', label: 'Reopen bugs' },
    ],
  },
  {
    group: 'QA',
    items: [
      { key: 'qa.create', label: 'Write test cases' },
      { key: 'qa.execute', label: 'Run tests' },
      { key: 'qa.verify', label: 'Pass QA on tasks' },
    ],
  },
  {
    group: 'Chat',
    items: [
      { key: 'chat.send', label: 'Post messages' },
      { key: 'chat.manage_channels', label: 'Manage channels' },
    ],
  },
  {
    group: 'Releases',
    items: [
      { key: 'releases.manage', label: 'Plan releases' },
      { key: 'releases.deploy', label: 'Record deployments' },
    ],
  },
]

export function getPermissionLabel(key) {
  for (const group of RESTRICTABLE_PERMISSIONS) {
    const item = group.items.find((entry) => entry.key === key)
    if (item) return item.label
  }
  return key
}

/** Most to least powerful. */
export const ROLES = [
  {
    key: 'admin',
    label: 'Admin',
    tone: 'violet',
    description: 'Sees and runs every project, and adds people, changes roles and resets passwords.',
  },
  {
    key: 'manager',
    label: 'Manager',
    tone: 'blue',
    description: 'Creates projects and runs the projects they’re a member of, with their teams.',
  },
  {
    key: 'member',
    label: 'Member',
    tone: 'teal',
    description: 'Sees and works in the projects they belong to; their project role decides the rest.',
  },
  {
    key: 'viewer',
    label: 'Viewer',
    tone: 'neutral',
    description: 'Can see the projects they belong to, but not change anything.',
  },
]

/**
 * What someone does in one project (backend: project/ProjectRole.java). A person can have a
 * different one in each project. It sits beside the workspace role above and never lifts it:
 * a viewer stays read-only whatever their project role.
 */
export const PROJECT_ROLES = [
  { key: 'project_manager', label: 'Project Manager', short: 'PM' },
  { key: 'team_lead', label: 'Team Lead', short: 'Lead' },
  { key: 'tech_lead', label: 'Tech Lead', short: 'Tech lead' },
  { key: 'frontend_developer', label: 'Frontend Developer', short: 'Frontend' },
  { key: 'backend_developer', label: 'Backend Developer', short: 'Backend' },
  { key: 'ui_ux_designer', label: 'UI/UX Designer', short: 'UI/UX' },
  { key: 'qa_engineer', label: 'QA Engineer', short: 'QA' },
]

/** Project roles that can change the project's members and their roles. */
export const MEMBER_MANAGING_PROJECT_ROLES = ['project_manager', 'team_lead']

export function getProjectRoleMeta(key) {
  return PROJECT_ROLES.find((role) => role.key === key) ?? null
}

export function getRoleMeta(key) {
  return ROLES.find((role) => role.key === key) ?? { key, label: key, tone: 'neutral', description: '' }
}
