/*
 * Sign-in and sessions. These talk to the real API (backend/) since Phase 7:
 * the backend checks passwords and keeps the session, the browser only holds
 * an HttpOnly session cookie it can't read.
 *
 *   fetchSession()                -> GET  /api/auth/session   { authenticated, user, permissions }
 *   signIn(email, password)       -> POST /api/auth/login     same shape
 *   signOut()                     -> POST /api/auth/logout    204
 *   changePassword(current, next) -> PUT  /api/auth/password  204
 */
import { api } from './http.js'

export function fetchSession() {
  return api.get('/auth/session')
}

export function signIn(email, password) {
  // A wrong password is a 401 too, but it isn't "your session ended".
  return api.post('/auth/login', { body: { email, password }, quietUnauthorized: true })
}

export function signOut() {
  return api.post('/auth/logout')
}

export function changePassword(currentPassword, newPassword) {
  return api.put('/auth/password', { body: { currentPassword, newPassword } })
}
