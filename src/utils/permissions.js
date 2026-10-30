/*
 * Permission checks for the UI (pure functions). These only decide what to
 * show; the API enforces the same rules on every request (AccessPolicy.java).
 */
import { MEMBER_MANAGING_PROJECT_ROLES, PERMISSIONS } from '@/constants/roles.js'

/** @param {string[]} permissions  From the session. */
export function hasPermission(permissions, permission) {
  return permissions.includes(permission)
}

/**
 * May this person change tasks, tests and chat in the project?
 * Managers and admins: every project. Members: projects they belong to. Viewers: none.
 */
export function canWorkInProject(permissions, userId, project) {
  if (!project) return false
  if (hasPermission(permissions, PERMISSIONS.WORK_IN_ANY_PROJECT)) return true
  return hasPermission(permissions, PERMISSIONS.WORK_IN_OWN_PROJECTS) && project.memberIds.includes(userId)
}

/** The person's project role in the project (a PROJECT_ROLES key), or null. */
export function projectRoleOf(project, userId) {
  return project?.memberRoles?.[userId] ?? null
}

/**
 * May this person change the project's members and their project roles?
 * Managers and admins: every project. The project's Project Manager or Team Lead: that project,
 * unless their workspace role is viewer. (The API also stops leads from touching the
 * Project Manager and anyone from changing their own role.)
 */
export function canManageProjectMembers(permissions, userId, project) {
  if (!project) return false
  if (hasPermission(permissions, PERMISSIONS.MANAGE_PROJECTS)) return true
  return (
    hasPermission(permissions, PERMISSIONS.WORK_IN_OWN_PROJECTS) &&
    MEMBER_MANAGING_PROJECT_ROLES.includes(projectRoleOf(project, userId))
  )
}

/** A short explanation for a disabled control, e.g. in a tooltip or a notice. */
export function readOnlyReason(permissions) {
  if (hasPermission(permissions, PERMISSIONS.WORK_IN_OWN_PROJECTS)) {
    return 'Only members of this project can make changes here.'
  }
  return 'Your role (viewer) can see everything but not make changes.'
}
