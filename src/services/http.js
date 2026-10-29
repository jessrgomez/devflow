/*
 * The one place that talks HTTP to the DevFlow API (backend/).
 * Phase 7 uses it for sign-in and accounts; Phase 8 moves every service onto it.
 *
 * - Requests go to /api on this same origin (the Vite dev server passes them to
 *   the API), so the browser sends the session cookie by itself.
 * - Every change (POST/PUT/PATCH/DELETE) carries the CSRF token: the API's
 *   XSRF-TOKEN cookie, copied into the X-XSRF-TOKEN header.
 * - Error responses (RFC 9457 problem details) become an ApiError with the
 *   server's user-facing message and field errors.
 */

const CSRF_COOKIE = 'XSRF-TOKEN'
const CSRF_HEADER = 'X-XSRF-TOKEN'
const UNREACHABLE_MESSAGE =
  "The DevFlow server didn't answer. Make sure the backend is running, then try again."

export class ApiError extends Error {
  /**
   * @param {string} message  Safe to show to the user as is.
   * @param {Object} details
   * @param {number} details.status  HTTP status (0 when the server couldn't be reached).
   * @param {Object} details.errors  { fieldName: message } for validation errors.
   */
  constructor(message, { status, errors = {} }) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.errors = errors
  }
}

let unauthorizedHandler = null

/** Called whenever the API answers 401 (the session ended), e.g. to show the sign-in page. */
export function onUnauthorized(handler) {
  unauthorizedHandler = handler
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
 * @param {*}      [options.body]   Sent as JSON.
 * @param {boolean} [options.quietUnauthorized]  Don't call the 401 handler (e.g. a wrong password).
 */
export async function apiRequest(method, path, { body, quietUnauthorized = false } = {}) {
  const headers = { Accept: 'application/json' }
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (method !== 'GET') {
    const token = readCookie(CSRF_COOKIE)
    if (token) headers[CSRF_HEADER] = token
  }

  let response
  try {
    response = await fetch(`/api${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      credentials: 'same-origin',
    })
  } catch {
    throw new ApiError(UNREACHABLE_MESSAGE, { status: 0 })
  }

  if (response.status === 204) return null
  const data = await readJson(response)
  if (response.ok) return data

  // A dev proxy with no API behind it answers 5xx without a problem body.
  const message = data?.detail || (response.status >= 500 ? UNREACHABLE_MESSAGE : `Request failed (${response.status}).`)
  const error = new ApiError(message, { status: response.status, errors: data?.errors ?? {} })
  if (response.status === 401 && !quietUnauthorized) unauthorizedHandler?.(error)
  throw error
}

export const api = {
  get: (path, options) => apiRequest('GET', path, options),
  post: (path, options) => apiRequest('POST', path, options),
  put: (path, options) => apiRequest('PUT', path, options),
  patch: (path, options) => apiRequest('PATCH', path, options),
}
