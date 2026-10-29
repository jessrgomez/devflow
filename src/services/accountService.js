/*
 * People and their accounts (Team & roles page). Admins only; the API checks it.
 *
 *   fetchAccounts(params)            -> GET    /api/admin/users?status=&q=&role=&eligibleOnly=&page=&size=
 *                                       { items, page, size, totalItems, totalPages, counts }
 *   createAccount(input)             -> POST   /api/admin/users        { name, email, title, role, password }
 *   updateAccount(userId, changes)   -> PATCH  /api/admin/users/{id}   { role?, active? }
 *   resetPassword(userId, password)  -> PUT    /api/admin/users/{id}/password
 *   removeAccount(userId)            -> DELETE /api/admin/users/{id}   (soft; 30 days after deactivation)
 *   restoreAccount(userId)           -> POST   /api/admin/users/{id}/restore   (back to deactivated)
 *   fetchAccountHistory(userId)      -> GET    /api/admin/audit-log?userId=
 * Every account is { id, name, ..., role, active, deactivatedAt, removedAt, removableFrom, eligibleForRemoval }.
 */
import { api } from './http.js'

/** @param {{ status, q, role, eligibleOnly, page, size }} params */
export function fetchAccounts({ status = 'active', q = '', role = '', eligibleOnly = false, page = 0, size = 20 } = {}) {
  const query = new URLSearchParams({ status, q, role, eligibleOnly: String(eligibleOnly), page, size })
  return api.get(`/admin/users?${query}`, { simulatable: true })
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

export function removeAccount(userId) {
  return api.delete(`/admin/users/${encodeURIComponent(userId)}`)
}

export function restoreAccount(userId) {
  return api.post(`/admin/users/${encodeURIComponent(userId)}/restore`)
}

/** The account's audit log, newest first: { items: [{ action, actorId, summary, createdAt }], ... } */
export function fetchAccountHistory(userId, { page = 0, size = 50 } = {}) {
  const query = new URLSearchParams({ userId, page, size })
  return api.get(`/admin/audit-log?${query}`)
}
