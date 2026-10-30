/*
 * Workspace data: everyone in the workspace and the projects.
 * Who is signed in comes from the session (authService).
 *   fetchUsers()     -> GET /api/users
 *   fetchProjects()  -> GET /api/projects
 */
import { api } from './http.js'

export function fetchUsers() {
  return api.get('/users')
}

export function fetchProjects() {
  return api.get('/projects')
}

/** { projectId: [permission keys] } for each project you can see (see PROJECT_PERMISSIONS). */
export function fetchProjectPermissions() {
  return api.get('/projects/permissions', { simulatable: true })
}
