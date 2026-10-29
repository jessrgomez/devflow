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

export function getRoleMeta(key) {
  return ROLES.find((role) => role.key === key) ?? { key, label: key, tone: 'neutral', description: '' }
}
