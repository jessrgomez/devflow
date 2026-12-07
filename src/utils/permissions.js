/*
 * Permission checks for the UI (pure functions). These only decide what to
 * show; the API enforces the same rules on every request (AccessPolicy.java).
 */
import { KEPT_WHEN_READ_ONLY, PERMISSIONS, PROJECT_PERMISSIONS, REQUIRED_VIEW, VIEW_KEYS } from '@/constants/roles.js'

/** @param {string[]} permissions  From the session. */
export function hasPermission(permissions, permission) {
  return permissions.includes(permission)
}

/**
 * Team & roles opens for admins (workspace accounts and roles), for whoever may see the role
 * permissions, and for whoever may change some project's members (managers, a Project Manager or
 * Team Lead), who only see project members there.
 */
export function canOpenTeamPage(permissions, permissionsByProject) {
  return (
    hasPermission(permissions, PERMISSIONS.MANAGE_USERS) ||
    hasPermission(permissions, PERMISSIONS.VIEW_USERS) ||
    hasPermission(permissions, PERMISSIONS.VIEW_PERMISSIONS) ||
    Object.values(permissionsByProject ?? {}).some((keys) => keys.includes(PROJECT_PERMISSIONS.MANAGE_MEMBERS))
  )
}

/**
 * May the person open this module (an entry of MODULES)? The one rule behind the sidebar, the
 * router guard and the layout's "you lost access" redirect. Only decides what to show: the API
 * checks every request.
 *
 * A module with a view key (Issues & Bugs: bugs.view, QA Center: qa.view, Team Chat: chat.view,
 * Releases: releases.view) opens for whoever has it in at least one project; which projects it
 * shows is canOpenModuleIn's to decide.
 *
 * @param {{ access?: string, view?: string }} module
 * @param {{ permissions: string[], permissionsByProject: object, workspaceLoaded?: boolean }} context
 *   workspaceLoaded false: project permissions haven't arrived yet, so project modules stay
 *   visible (the router waits for them before deciding).
 */
export function canOpenModule(module, { permissions, permissionsByProject, workspaceLoaded = true }) {
  if (!module) return true
  switch (module.access ?? 'everyone') {
    case 'projects':
      if (!workspaceLoaded) return true
      if (module.view) {
        const projects = Object.values(permissionsByProject ?? {})
        // No project at all yet: those who see every project keep the module (its "no projects" page).
        if (projects.length === 0) return hasPermission(permissions, PERMISSIONS.WORK_IN_ANY_PROJECT)
        return projects.some((keys) => keys.includes(module.view))
      }
      return (
        hasPermission(permissions, PERMISSIONS.WORK_IN_ANY_PROJECT) ||
        (module.name === 'projects' && hasPermission(permissions, PERMISSIONS.CREATE_PROJECTS)) ||
        Object.keys(permissionsByProject ?? {}).length > 0
      )
    case 'team':
      return canOpenTeamPage(permissions, permissionsByProject)
    default:
      return true
  }
}

/**
 * May the person open this module for this project (a page like /qa/WEB)? They must see the
 * project, and the module's view key there if it has one.
 */
export function canOpenModuleIn(module, permissionsByProject, project) {
  if (!module || !project) return true
  const keys = permissionsByProject?.[project.id ?? project]
  if (!keys) return false
  return !module.view || keys.includes(module.view)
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

/**
 * May this person be given work (picked as an assignee)? Their workspace role must work in the
 * projects they're on, per the role permission matrix: the API says so as `canWork` on each user;
 * without it (e.g. an entry from before), viewers can't and everyone else can, as by default.
 */
export function canBeGivenWork(user) {
  return user?.canWork ?? user?.role !== 'viewer'
}

const WORK = ['tasks.create', 'tasks.update', 'bugs.create', 'bugs.update', 'bugs.reopen', 'chat.send', 'chat.manage_channels',
  'meetings.manage', 'meetings.participate']
/** Every role, viewers too (V15): starting a call on the project's call link. */
const CALLS = ['meetings.start_call']
const RUN_PROJECT = ['tasks.assign', 'bugs.assign', 'bugs.triage', 'bugs.close', 'qa.create', 'qa.execute', 'releases.manage',
  'releases.deploy', 'projects.update', 'settings.manage_project', 'projects.manage_members']
const LEAD = ['tasks.assign', 'bugs.assign', 'bugs.triage', 'bugs.close']
const TESTER = ['bugs.verify', 'qa.verify', 'qa.create', 'qa.execute']

/**
 * The role permission matrix DevFlow ships with (backend: RoleGrants.defaults(), the V11, V15 and V18 rows), in
 * the shape GET /api/admin/permissions sends. Used until the configured one has loaded.
 */
export const DEFAULT_GRANTS = {
  workspace: {
    admin: ['projects.create', 'projects.manage', 'projects.work_in_any', 'projects.work_in_own', 'users.view',
      'users.manage', 'users.deactivate', 'users.remove', 'users.restore', 'settings.manage_system',
      'permissions.view', 'permissions.manage'],
    manager: ['projects.create', 'projects.manage', 'projects.work_in_own'],
    member: ['projects.work_in_own'],
    viewer: [],
  },
  inProjects: {
    admin: [...VIEW_KEYS, ...CALLS, ...WORK, ...RUN_PROJECT],
    manager: [...VIEW_KEYS, ...CALLS, ...WORK, ...RUN_PROJECT],
    member: [...VIEW_KEYS, ...CALLS, ...WORK],
    viewer: [...VIEW_KEYS, ...CALLS],
  },
  projectRoles: {
    project_manager: [...LEAD, 'releases.manage', 'settings.manage_project', 'projects.manage_members'],
    team_lead: [...LEAD, ...TESTER, 'tasks.review', 'projects.manage_members'],
    tech_lead: [...LEAD, ...TESTER, 'tasks.review', 'releases.manage', 'releases.deploy'],
    frontend_developer: [],
    backend_developer: [],
    ui_ux_designer: [],
    qa_engineer: [...TESTER],
    none: ['qa.create', 'qa.execute'],
  },
}

/**
 * What a workspace role (admin, manager, member, viewer) and project role give in a project with
 * this role permission matrix, without restrictions: the mirror of ProjectPermissions (backend),
 * tested against the same table (backend/src/test/resources/permission-matrix.json, default
 * matrix). Only for previews, such as which permissions the Members & roles dialog offers to
 * restrict; the API decides.
 */
export function projectPermissionsFor({ workspaceRole, isMember, projectRole = null }, grants = DEFAULT_GRANTS) {
  const workspace = grants.workspace?.[workspaceRole] ?? []
  const sees = isMember || workspace.includes('projects.work_in_any')
  if (!sees) return []
  const works = workspace.includes('projects.work_in_any') || (isMember && workspace.includes('projects.work_in_own'))
  const granted = new Set(['projects.view', ...(grants.inProjects?.[workspaceRole] ?? [])])
  if (isMember) {
    for (const key of grants.projectRoles?.[projectRole ?? 'none'] ?? []) granted.add(key)
  }
  const effective = [...granted].filter((key) => works || KEPT_WHEN_READ_ONLY.includes(key))
  return effective.filter((key) => !REQUIRED_VIEW[key] || effective.includes(REQUIRED_VIEW[key])).sort()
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
  return 'Your workspace role can see your projects but not make changes.'
}
