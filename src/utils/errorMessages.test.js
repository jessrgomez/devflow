import { describe, expect, it, vi } from 'vitest'
import { LocalDatabaseError } from '@/offline/database.js'
import { ApiError } from '@/services/http.js'
import {
  ERROR_CATEGORIES,
  ERROR_MESSAGES,
  SIGN_IN_MESSAGES,
  describeError,
  localSaveMessage,
  logDiagnostic,
  requestFailureMessage,
  unreachableSignInMessage,
} from './errorMessages.js'

const api = (status, extra = {}) => new ApiError(extra.message ?? 'From the server.', { status, ...extra })

describe('error messages (Step 9)', () => {
  it('tells no network from a server that doesn’t answer, and never calls a refusal an outage', () => {
    expect(describeError(api(0), { online: false })).toEqual({ category: ERROR_CATEGORIES.NETWORK, message: ERROR_MESSAGES.network })
    expect(describeError(api(0), { online: true }).category).toBe(ERROR_CATEGORIES.BACKEND_UNAVAILABLE)
    expect(describeError(api(503), { online: true }).category).toBe(ERROR_CATEGORIES.BACKEND_UNAVAILABLE)
    expect(describeError(api(401)).category).toBe(ERROR_CATEGORIES.AUTH_EXPIRED)
    expect(describeError(api(403, { message: 'Bugs are turned off for you.' }))).toEqual({
      category: ERROR_CATEGORIES.ACCESS_DENIED, message: 'Bugs are turned off for you.',
    })
    expect(describeError(api(409, { code: 'version_conflict' })).category).toBe(ERROR_CATEGORIES.CONFLICT)
    expect(describeError(api(400, { message: 'Check the form.', errors: { title: 'Too short.' } }))).toEqual({
      category: ERROR_CATEGORIES.VALIDATION, message: 'Check the form. Too short.',
    })
  })

  it('never shows the phone database’s technical text', () => {
    const technical = new LocalDatabaseError('query_failed', 'A local database operation failed: CHECK constraint failed: status IN (…)')
    expect(describeError(technical)).toEqual({ category: ERROR_CATEGORIES.LOCAL_STORAGE, message: ERROR_MESSAGES.localSaveFailed })
    expect(localSaveMessage(technical)).toBe(ERROR_MESSAGES.localSaveFailed)
    const readable = new LocalDatabaseError('not_found', 'This task isn’t saved on this phone any more.')
    expect(localSaveMessage(readable)).toBe('Couldn’t save this on your phone, so nothing changed. This task isn’t saved on this phone any more.')
  })

  it('keeps DevFlow’s own rules, but not a JavaScript engine’s message', () => {
    expect(describeError(new TypeError('Move it one step at a time.')).message).toBe('Move it one step at a time.')
    expect(describeError(new TypeError('Cannot read properties of undefined (reading \'id\')')).message).toBe(ERROR_MESSAGES.unexpected)
    expect(localSaveMessage(new TypeError('x is not a function'))).toBe(ERROR_MESSAGES.localSaveFailed)
  })

  it('signing in with no answer: "connect" only when the phone has no network (found on the emulator, Step 10)', () => {
    expect(unreachableSignInMessage(false)).toBe(SIGN_IN_MESSAGES.offline)
    expect(unreachableSignInMessage(true)).toBe(SIGN_IN_MESSAGES.serverUnavailable)
    expect(SIGN_IN_MESSAGES.serverUnavailable).not.toMatch(/connect to the internet/i)
  })

  it('logs only the name, code and message for developers', () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    logDiagnostic('Saving', new LocalDatabaseError('query_failed', 'disk full'))
    expect(warn).toHaveBeenCalledWith('Saving:', 'LocalDatabaseError', 'query_failed', 'disk full')
    warn.mockRestore()
  })
})

describe('a failed request’s message when the server sent none (Step 9)', () => {
  it('no answer: no internet, or the server out of reach; too slow: said so', () => {
    expect(requestFailureMessage({ status: 0, online: false })).toBe(ERROR_MESSAGES.noInternet)
    expect(requestFailureMessage({ status: 0, online: true })).toBe(ERROR_MESSAGES.backendUnavailable)
    expect(requestFailureMessage({ status: 0, code: 'timeout', online: false })).toBe(ERROR_MESSAGES.timeout)
  })

  it('each status in plain words, never a code or anything technical', () => {
    expect(requestFailureMessage({ status: 401 })).toBe(ERROR_MESSAGES.authExpired)
    expect(requestFailureMessage({ status: 403 })).toBe(ERROR_MESSAGES.accessDenied)
    expect(requestFailureMessage({ status: 404 })).toBe(ERROR_MESSAGES.notFound)
    expect(requestFailureMessage({ status: 500 })).toBe(ERROR_MESSAGES.backendUnavailable)
    expect(requestFailureMessage({ status: 503 })).toBe(ERROR_MESSAGES.backendUnavailable)
    expect(requestFailureMessage({ status: 418 })).toBe(ERROR_MESSAGES.unexpected)
    for (const message of Object.values(ERROR_MESSAGES)) expect(message).not.toMatch(/\d{3}|backend|api|http/i)
  })

  it('describeError says a timeout as one', () => {
    expect(describeError(api(0, { code: 'timeout' }))).toEqual({ category: ERROR_CATEGORIES.BACKEND_UNAVAILABLE, message: ERROR_MESSAGES.timeout })
  })
})
