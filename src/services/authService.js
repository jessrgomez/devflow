/*
 * Sign-in and sessions. These talk to the real API (backend/) since Phase 7:
 * the backend checks passwords and keeps the session, the browser only holds
 * an HttpOnly session cookie it can't read.
 *
 *   fetchSession()                -> GET  /api/auth/session   { authenticated, user, permissions }
 *   signIn(email, password)       -> POST /api/auth/login     same shape
 *   signOut()                     -> POST /api/auth/logout    204
 *   changePassword(current, next) -> PUT  /api/auth/password  204
 *   signOutOtherDevices()         -> POST /api/auth/device/sign-out-others  { signedOut }
 *
 * The Android app signs in with tokens instead (platform/deviceSession.js): same answers, other
 * endpoints. Browsers never load that code.
 */
import { isNativeApp } from '@/platform/platform.js'
import { api } from './http.js'

const device = () => import('@/platform/deviceSession.js').then((module) => module.deviceSession)

export async function fetchSession() {
  if (isNativeApp()) return (await device()).fetchSession()
  return api.get('/auth/session')
}

export async function signIn(email, password) {
  if (isNativeApp()) return (await device()).signIn(email, password)
  // A wrong password is a 401 too, but it isn't "your session ended".
  return api.post('/auth/login', { body: { email, password }, quietUnauthorized: true })
}

export async function signOut() {
  if (isNativeApp()) return (await device()).signOut()
  return api.post('/auth/logout')
}

export function changePassword(currentPassword, newPassword) {
  return api.put('/auth/password', { body: { currentPassword, newPassword } })
}

/** Signs out the person's phones (in the Android app: all but this one). */
export function signOutOtherDevices() {
  return api.post('/auth/device/sign-out-others')
}
