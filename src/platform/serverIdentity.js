/*
 * The DevFlow DEV, UAT and production apps only talk to the server of their own environment: before signing in
 * and before sending changes made offline, the server is asked which one it is (GET /api/health,
 * `environment`). Another answer (a DEV server at the UAT app's address, a production one, an older
 * server that doesn't say) stops there: nothing is signed in, nothing is sent, and the changes stay on
 * the phone. The server decides what its environment is (EnvironmentGuard), not this app.
 *
 * Builds without an environment (web, the local Android build) don't ask.
 */
import { ApiError, UNREACHABLE_MESSAGE } from '@/services/http.js'

export const ENVIRONMENT_MISMATCH = 'environment_mismatch'

const LABELS = { dev: 'DEV', uat: 'UAT', prod: 'production', test: 'test' }

/** For the sign-in form and the sync message; never shows the server's address. */
export function environmentMismatchMessage(expected, actual) {
  const app = `DevFlow ${LABELS[expected] ?? expected}`
  const server = actual ? `a ${LABELS[actual] ?? actual} server` : 'a server that doesn’t say which environment it is'
  return `This is the ${app} app, but its server address leads to ${server}. ` +
    'Nothing was signed in or sent, so test data doesn’t mix. Ask the team for the right app.'
}

/**
 * @param {Object} options
 * @param {string} options.baseUrl   the API's address, as the app has it built in
 * @param {string} options.expected  this build's environment ('' : no check)
 * @param {number} [options.cacheMs]  a confirmed answer is kept this long (no request per session
 *   check); a refused one is never kept. `verifyServer({ fresh: true })` always asks.
 * @returns {(options?: { fresh?: boolean }) => Promise<void>} resolves when the server is this environment's; rejects with an
 *   ApiError: status 0 when it can't be reached, status 421 and code environment_mismatch otherwise
 */
export function createServerCheck({
  baseUrl,
  expected,
  fetch = globalThis.fetch?.bind(globalThis),
  timeoutMs = 10_000,
  cacheMs = 60_000,
  now = Date.now,
}) {
  let confirmedAt = null
  return async function verifyServer({ fresh = false } = {}) {
    if (!expected) return
    if (!fresh && confirmedAt !== null && now() - confirmedAt < cacheMs) return
    let response
    try {
      response = await fetch(`${baseUrl}/api/health`, {
        headers: { Accept: 'application/json' },
        credentials: 'omit',
        signal: AbortSignal.timeout(timeoutMs),
      })
    } catch {
      throw new ApiError(UNREACHABLE_MESSAGE, { status: 0 })
    }
    let data = null
    try {
      data = await response.json()
    } catch {
      // not JSON: stays null
    }
    // A proxy or a sleeping host answering for the server: like no answer (tried again later).
    if ((data === null || typeof data !== 'object') && response.status >= 500) {
      throw new ApiError(UNREACHABLE_MESSAGE, { status: 0 })
    }
    const actual = typeof data?.environment === 'string' ? data.environment : ''
    if (actual !== expected) {
      confirmedAt = null
      throw new ApiError(environmentMismatchMessage(expected, actual), { status: 421, code: ENVIRONMENT_MISMATCH })
    }
    confirmedAt = now()
  }
}
