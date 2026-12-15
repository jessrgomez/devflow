/*
 * The one place that talks HTTP to the DevFlow API (backend/). Every service
 * goes through it (live updates use a WebSocket, see liveService.js).
 *
 * - Requests go to /api on this same origin (the Vite dev server passes them to
 *   the API), so the browser sends the session cookie by itself.
 * - Every change (POST/PUT/PATCH/DELETE) carries the CSRF token: the API's
 *   XSRF-TOKEN cookie, copied into the X-XSRF-TOKEN header.
 * - A body is sent as JSON, or as multipart when it is a FormData (file uploads).
 * - Error responses (RFC 9457 problem details) become an ApiError with the
 *   server's user-facing message and field errors.
 *
 * The Android app signs in with tokens instead (platform/deviceSession.js calls
 * useTokenAuth): requests go to the API's address with "Authorization: Bearer",
 * no cookies and no CSRF token, and an expired access token is renewed once and
 * the request sent again. Browsers never use this.
 */

import { IS_DEMO } from '@/demo/demoMode.js'
import { ERROR_MESSAGES, requestFailureMessage } from '@/utils/errorMessages.js'

const CSRF_COOKIE = 'XSRF-TOKEN'
const CSRF_HEADER = 'X-XSRF-TOKEN'
/** No answer from DevFlow's server (Step 9: worded for people, the same as ERROR_MESSAGES.backendUnavailable). */
export const UNREACHABLE_MESSAGE = ERROR_MESSAGES.backendUnavailable

/*
 * DEV-ONLY preview of loading and error states, against the real API. Add one to the URL:
 *   ?simulate=loading     page data never arrives (loading state stays visible)
 *   ?simulate=error       page data fails to load (error state + retry)
 *   ?simulate=save-error  every change fails (form errors, cards snapping back, unsent text kept)
 * "Page data" is what a page loads its content with (requests marked `simulatable`),
 * so the session, the top bar and sign-in keep working. Ignored in production builds.
 */
function simulatedFailure(method, path, simulatable) {
  if (!import.meta.env.DEV) return null
  const scenario = new URLSearchParams(window.location.search).get('simulate')
  if (method === 'GET' && simulatable && scenario === 'loading') return new Promise(() => {})
  if (method === 'GET' && simulatable && scenario === 'error') {
    return Promise.reject(new ApiError('Simulated loading failure (dev preview: ?simulate=error).', { status: 0 }))
  }
  if (method !== 'GET' && scenario === 'save-error' && !path.startsWith('/auth/')) {
    return Promise.reject(
      new ApiError('The changes could not be saved (dev preview: ?simulate=save-error).', { status: 0 }),
    )
  }
  return null
}

export class ApiError extends Error {
  /**
   * @param {string} message  Safe to show to the user as is.
   * @param {Object} details
   * @param {number} details.status  HTTP status (0 when the server couldn't be reached).
   * @param {Object} details.errors  { fieldName: message } for validation errors.
   * @param {string|null} details.code  The server's stable code (ErrorCodes.java: version_conflict,
   *   not_member...), or 'timeout' / 'malformed_response' for an answer that never came or wasn't the API's.
   * @param {*} details.current  With version_conflict: the record as the server has it now.
   * @param {number|null} details.retryAfter  Seconds to wait (the Retry-After header), if given.
   */
  constructor(message, { status, errors = {}, code = null, current = null, retryAfter = null }) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.errors = errors
    this.code = code
    this.current = current
    this.retryAfter = retryAfter
  }
}

/** Seconds from a Retry-After header (seconds or an HTTP date), or null. */
export function retryAfterSeconds(value, now = Date.now()) {
  if (!value) return null
  if (/^\d+$/.test(value.trim())) return Number(value.trim())
  const at = Date.parse(value)
  return Number.isNaN(at) ? null : Math.max(0, Math.ceil((at - now) / 1000))
}

let unauthorizedHandler = null
let forbiddenHandler = null
/** The Android app's token sign-in, or null (browsers: the session cookie). */
let tokenAuth = null

/**
 * Android app only: send requests with the app's tokens instead of the session cookie.
 * @param {Object} auth
 * @param {string} auth.baseUrl  The API's address ('' for this origin).
 * @param {() => Promise<string|null>} auth.accessToken  The current access token (renewed when it ran out), or null.
 * @param {(refusedToken: string) => Promise<boolean>} auth.renew  Gets a new access token after a 401 (unless the
 *   refused one was already replaced meanwhile); false when the app must sign in again.
 */
export function useTokenAuth(auth) {
  tokenAuth = auth ?? null
}

/** Requests that carry a password or refresh token themselves: no access token is added, and a 401 isn't retried. */
const TOKEN_REQUESTS = new Set(['/auth/device/login', '/auth/device/refresh', '/auth/device/logout'])

/** Called whenever the API answers 401 (the session ended), e.g. to show the sign-in page. */
export function onUnauthorized(handler) {
  unauthorizedHandler = handler
}

/**
 * Called whenever the API answers 403: the screen offered something the person may no longer do
 * (a role, membership or restriction changed), so their permissions should be loaded again.
 */
export function onForbidden(handler) {
  forbiddenHandler = handler
}

function readCookie(name) {
  const entry = document.cookie.split('; ').find((part) => part.startsWith(`${name}=`))
  return entry ? decodeURIComponent(entry.slice(name.length + 1)) : null
}

async function readJson(response) {
  const type = response.headers.get('Content-Type') ?? ''
  if (!type.includes('json')) return null
  try {
    return await response.json()
  } catch {
    return null
  }
}

/**
 * @param {string} method
 * @param {string} path    Under /api, e.g. "/auth/session".
 * @param {Object} [options]
 * @param {*}      [options.body]   Sent as JSON, or as multipart if it is a FormData.
 * @param {boolean} [options.quietUnauthorized]  Don't call the 401 handler (e.g. a wrong password).
 * @param {boolean} [options.simulatable]  Page data that the dev-only ?simulate= switch applies to.
 * @param {AbortSignal} [options.signal]  Cancels the request (it then rejects with an AbortError, not an ApiError).
 * @param {Object} [options.headers]  Extra headers (sending changes made offline: Idempotency-Key, If-Match, Recorded-At).
 * @param {number} [options.timeoutMs]  Gives up after this long: an ApiError with status 0 and code 'timeout'.
 * @param {() => boolean} [options.stillCurrent]  Whether the request still belongs to the person signed in
 *   (checked before resending it after a 401).
 * @param {boolean} [options.requireJson]  A success must be the API's JSON; anything else (a Wi-Fi sign-in
 *   page, a cut-off answer) is an ApiError with status 0 and code 'malformed_response', not a success.
 */
export async function apiRequest(method, path, options = {}) {
  // DevFlow Demo build: the demo answers on the phone, nothing is sent (src/demo/). IS_DEMO is the
  // constant false in every other build, so this line and the demo code aren't in them.
  if (IS_DEMO) return demoRequest(method, path, options)
  const { body, quietUnauthorized = false, simulatable = false, timeoutMs = 0, requireJson = false } = options
  const signal = options.signal ?? (timeoutMs ? AbortSignal.timeout(timeoutMs) : undefined)
  const simulated = simulatedFailure(method, path, simulatable)
  if (simulated) return simulated

  const isForm = body instanceof FormData
  const headers = { ...(options.headers ?? {}), Accept: 'application/json' }
  // The browser sets the multipart Content-Type itself (it includes the boundary).
  if (body !== undefined && !isForm) headers['Content-Type'] = 'application/json'
  const withToken = tokenAuth && !TOKEN_REQUESTS.has(path)
  if (withToken) {
    const accessToken = await tokenAuth.accessToken()
    if (accessToken) headers.Authorization = `Bearer ${accessToken}`
  } else if (method !== 'GET' && !tokenAuth) {
    const token = readCookie(CSRF_COOKIE)
    if (token) headers[CSRF_HEADER] = token
  }

  let response
  try {
    response = await fetch(`${tokenAuth?.baseUrl ?? ''}/api${path}`, {
      method,
      headers,
      body: body === undefined || isForm ? body : JSON.stringify(body),
      credentials: tokenAuth ? 'omit' : 'same-origin',
      signal,
    })
  } catch (err) {
    if (err?.name === 'TimeoutError') throw new ApiError(requestFailureMessage({ code: 'timeout' }), { status: 0, code: 'timeout' })
    if (err?.name === 'AbortError') throw err // cancelled on purpose, e.g. a newer search started
    // No answer: no network on the device, or a network but no answer from the server.
    throw new ApiError(requestFailureMessage(), { status: 0 })
  }

  // The access token ran out (or was replaced): renew it once and send the request again. A request
  // that must stay with one person (`stillCurrent`, sending offline changes) isn't sent again, nor
  // reported as a 401, once someone else is signed in: it's dropped as no answer.
  const sentToken = headers.Authorization?.slice('Bearer '.length)
  const notCurrent = () => options.stillCurrent && !options.stillCurrent()
  if (response.status === 401 && withToken && sentToken && !options.retried) {
    if (notCurrent()) throw new ApiError(UNREACHABLE_MESSAGE, { status: 0, code: 'not_current' })
    if (await tokenAuth.renew(sentToken)) {
      if (notCurrent()) throw new ApiError(UNREACHABLE_MESSAGE, { status: 0, code: 'not_current' })
      return apiRequest(method, path, { ...options, retried: true })
    }
  }

  if (response.status === 204) return null
  const data = await readJson(response)
  if (response.ok) {
    if (requireJson && (data === null || typeof data !== 'object')) {
      throw new ApiError(UNREACHABLE_MESSAGE, { status: 0, code: 'malformed_response' })
    }
    return data
  }

  // A dev proxy with no API behind it answers 5xx without a problem body.
  // The server's own explanation; else one for the status (a dev proxy with no API behind it answers 5xx bare).
  const message = data?.detail || requestFailureMessage({ status: response.status })
  const error = new ApiError(message, {
    status: response.status,
    errors: data?.errors ?? {},
    code: typeof data?.code === 'string' ? data.code : null,
    current: data?.current ?? null,
    retryAfter: retryAfterSeconds(response.headers.get('Retry-After')),
  })
  if (response.status === 401 && !quietUnauthorized && !notCurrent()) unauthorizedHandler?.(error)
  if (response.status === 403) forbiddenHandler?.(error)
  throw error
}

/** The demo's answer, with the same 401 and 403 handling as a real one. */
async function demoRequest(method, path, options) {
  const { handleDemoRequest } = await import('@/demo/mockServer.js')
  try {
    return await handleDemoRequest(method, path, options)
  } catch (error) {
    if (error?.name === 'ApiError' && error.status === 401 && !options.quietUnauthorized) unauthorizedHandler?.(error)
    if (error?.name === 'ApiError' && error.status === 403) forbiddenHandler?.(error)
    throw error
  }
}

export const api = {
  get: (path, options) => apiRequest('GET', path, options),
  post: (path, options) => apiRequest('POST', path, options),
  put: (path, options) => apiRequest('PUT', path, options),
  patch: (path, options) => apiRequest('PATCH', path, options),
  delete: (path, options) => apiRequest('DELETE', path, options),
}
