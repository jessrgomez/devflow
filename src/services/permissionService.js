/*
 * The role permission matrix (Team & roles, Permissions). Reading it takes permissions.view or
 * managing some project's members; changing it takes permissions.manage (admins). The API checks it.
 *
 *   fetchPermissionMatrix()          -> GET /api/admin/permissions
 *       { workspace: { admin: [keys] ... }, inProjects: { admin: [keys] ... },
 *         projectRoles: { project_manager: [keys] ..., none: [keys] },
 *         locked: { admin: [keys] }, adminOnly: [keys], canManage, version }
 *   updatePermissionMatrix(matrix)   -> PUT /api/admin/permissions   { workspace, inProjects, projectRoles, version }
 *       Same answer. 400 { errors: { permissions } } when a guardrail is broken or a key or role is
 *       unknown or missing; 409 when `version` (the matrix the change was made from) is outdated.
 */
import { api } from './http.js'

export function fetchPermissionMatrix() {
  return api.get('/admin/permissions')
}

export function updatePermissionMatrix({ workspace, inProjects, projectRoles, version }) {
  return api.put('/admin/permissions', { body: { workspace, inProjects, projectRoles, version } })
}
