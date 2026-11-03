/*
 * Permission checks for the UI (pure functions). These only decide what to
 * show; the API enforces the same rules on every request (AccessPolicy.java).
 */
import { PERMISSIONS, PROJECT_PERMISSIONS } from '@/constants/roles.js'

/** @param {string[]} permissions  From the session. */
export function hasPermission(permissions, permission) {
  return permissions.includes(permission)
}

/**
 * Team & roles opens for admins (workspace accounts and roles) and for whoever may change some
 * project's members (managers, a Project Manager or Team Lead), who only see project members there.
 */
export function canOpenTeamPage(permissions, permissionsByProject) {
  return (
    hasPermission(permissions, PERMISSIONS.MANAGE_USERS) ||
    Object.values(permissionsByProject ?? {}).some((keys) => keys.includes(PROJECT_PERMISSIONS.MANAGE_MEMBERS))
  )
}

/**
 * May the person open this module (an entry of MODULES)? The one rule behind the sidebar, the
 * router guard and the layout's "you lost access" redirect. Only decides what to show: the API
 * checks every request.
 *
 * @param {{ access?: string }} module
 * @param {{ permissions: string[], permissionsByProject: object, workspaceLoaded?: boolean }} context
 *   workspaceLoaded false: project permissions haven't arrived yet, so project modules stay
 *   visible (the router waits for them before deciding).
 */
export function canOpenModule(module, { permissions, permissionsByProject, workspaceLoaded = true }) {
  if (!module) return true
  switch (module.access ?? 'everyone') {
    case 'projects':
      return (
        hasPermission(permissions, PERMISSIONS.WORK_IN_ANY_PROJECT) ||
        (module.name === 'projects' && hasPermission(permissions, PERMISSIONS.CREATE_PROJECTS)) ||
        !workspaceLoaded ||
        Object.keys(permissionsByProject ?? {}).length > 0
      )
    case 'team':
      return canOpenTeamPage(permissions, permissionsByProject)
    default:
      return true
  }
}

/**
 * Does the person have this permission in the project? `permissionsByProject` is what the API
 * sent ({ projectId: [keys] }); a project that isn't in it is one they can't see.
 */
export function hasProjectPermission(permissionsByProject, project, permission) {
  if (!project) return false
  return (permissionsByProject?.[project.id ?? project] ?? []).includes(permission)
}

/** The person's project role in the project (a PROJECT_ROLES key), or null. */
export function projectRoleOf(project, userId) {
  return project?.memberRoles?.[userId] ?? null
}

/** The permission keys restricted for this member of the project ([] for none). */
export function restrictionsOf(project, userId) {
  return project?.memberRestrictions?.[userId] ?? []
}

/**
 * Can the workspace role and membership change anything in the project at all (not a viewer,
 * not an outsider)? Restrictions don't change this; each action has its own permission.
 */
export function canWorkInProject(permissions, project, userId) {
  if (!project) return false
  if (hasPermission(permissions, PERMISSIONS.WORK_IN_ANY_PROJECT)) return true
  return hasPermission(permissions, PERMISSIONS.WORK_IN_OWN_PROJECTS) && (project.memberIds ?? []).includes(userId)
}

const WORKER = ['tasks.create', 'tasks.update', 'bugs.create', 'bugs.update', 'bugs.reopen', 'chat.send', 'chat.manage_channels']
const LEAD = ['tasks.assign', 'bugs.assign', 'bugs.triage', 'bugs.close']
const LEADS = ['project_manager', 'team_lead', 'tech_lead']
const TESTERS = ['team_lead', 'tech_lead', 'qa_engineer']
const NO_QA = ['project_manager', 'frontend_developer', 'backend_developer', 'ui_ux_designer']

/**
 * What a workspace role (admin, manager, member, viewer) and project role give in a project,
 * before restrictions: the mirror of ProjectPermissions.granted (backend), tested against the same
 * table (backend/src/test/resources/permission-matrix.json). Only for previews, such as which
 * permissions the Members & roles dialog offers to restrict; the API decides.
 */
export function projectPermissionsFor({ workspaceRole, isMember, projectRole = null }) {
  if (workspaceRole !== 'admin' && !isMember) return [] // only admins see every project
  // Admins anywhere, managers in their own projects: the leads' permissions (approvals excepted).
  const everyProject = workspaceRole === 'admin' || workspaceRole === 'manager'
  const granted = new Set(['projects.view'])
  if (!everyProject && workspaceRole !== 'member') return [...granted]
  const role = isMember ? projectRole : null
  const add = (keys) => keys.forEach((key) => granted.add(key))
  add(WORKER)
  if (everyProject || LEADS.includes(role)) add(LEAD)
  if (TESTERS.includes(role)) add(['bugs.verify', 'qa.verify'])
  if (role === 'team_lead' || role === 'tech_lead') granted.add('tasks.review')
  if (everyProject || !role || !NO_QA.includes(role)) add(['qa.create', 'qa.execute'])
  if (everyProject || role === 'project_manager' || role === 'tech_lead') granted.add('releases.manage')
  if (everyProject || role === 'tech_lead') granted.add('releases.deploy')
  if (everyProject) granted.add('projects.update')
  if (everyProject || role === 'project_manager') granted.add('settings.manage_project')
  if (everyProject || role === 'project_manager' || role === 'team_lead') granted.add('projects.manage_members')
  return [...granted].sort()
}

/**
 * The assignee choices for someone who may (tasks.assign) or may not assign work to others:
 * without it, only themselves, plus the current assignee so the form can show who it is.
 */
export function allowedAssignees(options, { canAssignOthers, userId, currentAssigneeId = null }) {
  if (canAssignOthers) return options
  return options.filter((option) => option.value === userId || option.value === currentAssigneeId)
}

/** True when the work belongs to someone else and this person may not take it from them. */
export function isAssigneeLocked({ canAssignOthers, userId, currentAssigneeId = null }) {
  return !canAssignOthers && Boolean(currentAssigneeId) && currentAssigneeId !== userId
}

/** A short explanation for a disabled control, e.g. in a tooltip or a notice. */
export function readOnlyReason(permissions) {
  if (hasPermission(permissions, PERMISSIONS.WORK_IN_OWN_PROJECTS)) {
    return 'Only members of this project can make changes here.'
  }
  return 'Your role (viewer) can see your projects but not make changes.'
}
