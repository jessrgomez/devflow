/*
 * Permission checks for the UI (pure functions). These only decide what to
 * show; the API enforces the same rules on every request (AccessPolicy.java).
 */
import { PERMISSIONS } from '@/constants/roles.js'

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

/** A short explanation for a disabled control, e.g. in a tooltip or a notice. */
export function readOnlyReason(permissions) {
  if (hasPermission(permissions, PERMISSIONS.WORK_IN_OWN_PROJECTS)) {
    return 'Only members of this project can make changes here.'
  }
  return 'Your role (viewer) can see everything but not make changes.'
}
