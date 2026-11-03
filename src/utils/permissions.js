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
