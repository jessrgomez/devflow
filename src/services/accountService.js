/*
 * People and their accounts (Team & roles page). Real API since Phase 7;
 * the API only lets admins make changes.
 *
 *   fetchAccounts()                  -> GET   /api/users
 *   createAccount(input)             -> POST  /api/admin/users        { name, email, title, role, password }
 *   updateAccount(userId, changes)   -> PATCH /api/admin/users/{id}   { role?, active? }
 *   resetPassword(userId, password)  -> PUT   /api/admin/users/{id}/password
 */
import { api } from './http.js'

export function fetchAccounts() {
  return api.get('/users')
}

export function createAccount(input) {
  return api.post('/admin/users', { body: input })
}

export function updateAccount(userId, changes) {
  return api.patch(`/admin/users/${encodeURIComponent(userId)}`, { body: changes })
}

export function resetPassword(userId, password) {
  return api.put(`/admin/users/${encodeURIComponent(userId)}/password`, { body: { password } })
}
