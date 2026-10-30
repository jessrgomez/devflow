/*
 * Workspace roles and permissions. The API decides who may do what
 * (backend: auth/Role.java, auth/AccessPolicy.java); these mirror it so the UI
 * can show the right buttons and explain why something isn't available.
 */

/** Permission strings sent by GET /api/auth/session. */
export const PERMISSIONS = {
  MANAGE_PROJECTS: 'projects:manage',
  WORK_IN_ANY_PROJECT: 'work:any-project',
  WORK_IN_OWN_PROJECTS: 'work:own-projects',
  MANAGE_USERS: 'users:manage',
}

/** Most to least powerful. */
export const ROLES = [
  {
    key: 'admin',
    label: 'Admin',
    tone: 'violet',
    description: 'Everything a manager can do, plus adding people, changing roles and resetting passwords.',
  },
  {
    key: 'manager',
    label: 'Manager',
    tone: 'blue',
    description: 'Creates and edits projects and their teams, and works in every project.',
  },
  {
    key: 'member',
    label: 'Member',
    tone: 'teal',
    description: 'Works on tasks, tests and chat in the projects they belong to.',
  },
  {
    key: 'viewer',
    label: 'Viewer',
    tone: 'neutral',
    description: 'Can see everything, but not change anything.',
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
