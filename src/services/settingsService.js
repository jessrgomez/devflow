/*
 * Settings (backend: settings/SettingsController.java).
 *
 *   updateProfile(changes)         -> PATCH /api/me                { name?, title?, avatarColor? } -> the user
 *   fetchPreferences()             -> GET   /api/me/preferences    { assigned, mentions, discussions, bugUpdates }
 *   updatePreferences(changes)     -> PATCH /api/me/preferences    same fields, any of them
 *   fetchWorkspace()               -> GET   /api/workspace         { name, sessionTimeoutMinutes } (everyone)
 *   fetchSystemSettings()          -> GET   /api/admin/settings    admins: + sessionTimeoutChoices, updatedAt, security
 *   updateSystemSettings(changes)  -> PATCH /api/admin/settings    admins: { workspaceName?, sessionTimeoutMinutes? }
 * A project's settings are its details: projectService.updateProject (settings.manage_project).
 */
import { api } from './http.js'

export function updateProfile(changes) {
  return api.patch('/me', { body: changes })
}

export function fetchPreferences() {
  return api.get('/me/preferences')
}

export function updatePreferences(changes) {
  return api.patch('/me/preferences', { body: changes })
}

export function fetchWorkspace() {
  return api.get('/workspace')
}

export function fetchSystemSettings() {
  return api.get('/admin/settings')
}

export function updateSystemSettings(changes) {
  return api.patch('/admin/settings', { body: changes })
}
