/*
 * The role permission matrix (Team & roles, Permissions). Reading it takes permissions.view or
 * managing some project's members; changing it takes permissions.manage (admins). The API checks it.
 *
 *   fetchPermissionMatrix()          -> GET /api/admin/permissions
 *       { workspace: { admin: [keys] ... }, inProjects: { admin: [keys] ... },
 *         projectRoles: { project_manager: [keys] ..., none: [keys] },
 *         locked: { admin: [keys] }, adminOnly: [keys], canManage }
 *   updatePermissionMatrix(matrix)   -> PUT /api/admin/permissions   { workspace, inProjects, projectRoles }
 *       Same answer. 400 { errors: { permissions } } when a guardrail is broken or a key is unknown.
 */
import { api } from './http.js'

export function fetchPermissionMatrix() {
  return api.get('/admin/permissions')
}

export function updatePermissionMatrix({ workspace, inProjects, projectRoles }) {
  return api.put('/admin/permissions', { body: { workspace, inProjects, projectRoles } })
}
