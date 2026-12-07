/*
 * Workspace roles and permissions. The API decides who may do what (backend: auth/Role.java,
 * auth/RoleGrants.java, auth/AccessPolicy.java); admins configure what each role gives (Team &
 * roles, Permissions). These mirror the keys so the UI can show the right buttons and explain why
 * something isn't available.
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
  VIEW_PERMISSIONS: 'permissions.view',
  MANAGE_PERMISSIONS: 'permissions.manage',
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
  VIEW_BUGS: 'bugs.view',
  VIEW_QA: 'qa.view',
  VIEW_CHAT: 'chat.view',
  VIEW_RELEASES: 'releases.view',
  CREATE_TESTS: 'qa.create',
  RUN_QA: 'qa.execute',
  VERIFY_TASKS: 'qa.verify',
  CHAT: 'chat.send',
  MANAGE_CHANNELS: 'chat.manage_channels',
  MANAGE_RELEASES: 'releases.manage',
  DEPLOY: 'releases.deploy',
  VIEW_MEETINGS: 'meetings.view',
  START_CALLS: 'meetings.start_call',
  MANAGE_MEETINGS: 'meetings.manage',
  PARTICIPATE_MEETINGS: 'meetings.participate',
}

/**
 * The view key each module's actions need as well (backend: ProjectPermission#requiredView):
 * without seeing Issues & Bugs nobody reports a bug, without seeing Team Chat nobody posts.
 */
export const REQUIRED_VIEW = {
  'bugs.create': 'bugs.view',
  'bugs.update': 'bugs.view',
  'bugs.assign': 'bugs.view',
  'bugs.triage': 'bugs.view',
  'bugs.verify': 'bugs.view',
  'bugs.close': 'bugs.view',
  'bugs.reopen': 'bugs.view',
  'qa.create': 'qa.view',
  'qa.execute': 'qa.view',
  'chat.send': 'chat.view',
  'chat.manage_channels': 'chat.view',
  'releases.manage': 'releases.view',
  'releases.deploy': 'releases.view',
  'meetings.start_call': 'meetings.view',
  'meetings.manage': 'meetings.view',
  'meetings.participate': 'meetings.view',
}

/** Seeing something: the project, or one of its modules. */
export const VIEW_KEYS = ['projects.view', 'bugs.view', 'qa.view', 'chat.view', 'releases.view', 'meetings.view']

/**
 * What a read-only role keeps where it doesn't work (a viewer, by default; backend:
 * ProjectPermission#keptWhenReadOnly): the view keys, and starting a call.
 */
export const KEPT_WHEN_READ_ONLY = [...VIEW_KEYS, 'meetings.start_call']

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
      { key: 'bugs.view', label: 'See Issues & Bugs' },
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
      { key: 'qa.view', label: 'See the QA Center' },
      { key: 'qa.create', label: 'Write test cases' },
      { key: 'qa.execute', label: 'Run tests' },
      { key: 'qa.verify', label: 'Pass QA on tasks' },
    ],
  },
  {
    group: 'Chat',
    items: [
      { key: 'chat.view', label: 'See Team Chat' },
      { key: 'chat.send', label: 'Post messages' },
      { key: 'chat.manage_channels', label: 'Manage channels' },
    ],
  },
  {
    group: 'Releases',
    items: [
      { key: 'releases.view', label: 'See Releases' },
      { key: 'releases.manage', label: 'Plan releases' },
      { key: 'releases.deploy', label: 'Record deployments' },
    ],
  },
  {
    group: 'Meetings',
    items: [
      { key: 'meetings.view', label: 'See Meetings' },
      { key: 'meetings.start_call', label: 'Start calls' },
      { key: 'meetings.manage', label: 'Schedule meetings' },
      { key: 'meetings.participate', label: 'Take part in meetings' },
    ],
  },
]

/**
 * The workspace permissions, grouped as the permission matrix shows them (Team & roles,
 * Permissions). Labels say what each lets the role do.
 */
export const WORKSPACE_PERMISSION_GROUPS = [
  {
    group: 'Projects',
    items: [
      { key: 'projects.work_in_own', label: 'Work in their projects', hint: 'Off: read-only, like a viewer' },
      { key: 'projects.work_in_any', label: 'See and work in every project', hint: 'Not only the ones they’re on' },
      { key: 'projects.create', label: 'Create projects' },
      { key: 'projects.manage', label: 'Oversee Project Managers', hint: 'Add, change or remove a Project Manager; restrict a Project Manager, manager or admin' },
    ],
  },
  {
    group: 'Team & roles',
    items: [
      { key: 'users.view', label: 'See every account' },
      { key: 'users.manage', label: 'Add people, change roles, reset passwords' },
      { key: 'users.deactivate', label: 'Deactivate and reactivate accounts' },
      { key: 'users.remove', label: 'Remove accounts' },
      { key: 'users.restore', label: 'Restore removed accounts' },
    ],
  },
  {
    group: 'Settings',
    items: [{ key: 'settings.manage_system', label: 'Change the workspace settings' }],
  },
  {
    group: 'Permissions',
    items: [
      { key: 'permissions.view', label: 'See the role permissions' },
      { key: 'permissions.manage', label: 'Change the role permissions' },
    ],
  },
]

/**
 * The project permissions, grouped by module as the permission matrix shows them: seeing the
 * project (its board and tasks) comes with being on it; the rest is configurable.
 */
export const PROJECT_PERMISSION_GROUPS = [
  {
    group: 'Project',
    items: [
      { key: 'projects.view', label: 'See the project, its board and tasks' },
      { key: 'projects.update', label: 'Edit the project' },
      { key: 'settings.manage_project', label: 'Edit project settings' },
      { key: 'projects.manage_members', label: 'Manage members' },
    ],
  },
  ...RESTRICTABLE_PERMISSIONS.filter((group) => group.group !== 'Project'),
]

export function getPermissionLabel(key) {
  for (const group of [...PROJECT_PERMISSION_GROUPS, ...WORKSPACE_PERMISSION_GROUPS]) {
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
 * different one in each project. It adds to the workspace role above where they work: by default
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
