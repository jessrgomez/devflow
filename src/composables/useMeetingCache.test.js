import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

// The Android app (or a browser), with the server and the phone's local data faked.
const platform = vi.hoisted(() => ({ native: true }))
vi.mock('@/platform/platform.js', () => ({ isNativeApp: () => platform.native, apiBaseUrl: () => '' }))

const phone = vi.hoisted(() => ({
  keepMeetingSnapshot: vi.fn(),
  readMeetingSnapshot: vi.fn(),
  readMeetingSnapshots: vi.fn(),
}))
vi.mock('@/platform/offlineMeetings.js', () => phone)

// Fresh modules per test: the native module is loaded once per module instance.
let useMeetingCache, MEETING_CACHE_ERRORS, OFFLINE_NO_DATA_MESSAGE, OFFLINE_EXPIRED_MESSAGE, useAuthStore, useWorkspaceStore

const alex = { id: 'u-1', name: 'Alex Rivera' }
const bea = { id: 'u-2', name: 'Bea Santos' }
/** The phone's clock in these tests: a day after the copies were kept. */
const NOW = '2026-12-11T09:00:00.000Z'
const KEPT_AT = '2026-12-10T08:00:00.000Z'
const decisions = { projectId: 'p-web', items: [{ id: 'dec-1', number: 1, canEdit: true }], total: 1, truncated: false, canManage: true }
/** The phone's copy as answered: every change flag false (readOnlyCopy). */
const keptDecisions = { ...decisions, items: [{ id: 'dec-1', number: 1, canEdit: false }], canManage: false }
const request = (extra = {}) => ({
  resource: 'decisions',
  scopeKey: 'p-web',
  projectId: 'p-web',
  fetch: vi.fn().mockResolvedValue(decisions),
  ...extra,
})
/** An ApiError-like failure: status 0 when the server couldn't be reached. */
const apiError = (status, code = null) => Object.assign(new Error(`HTTP ${status}`), { status, code, errors: {} })

function signIn({ offline = false, permissions = { 'p-web': ['projects.view', 'meetings.view'], 'p-pay': ['projects.view'] } } = {}) {
  const auth = useAuthStore()
  auth.user = alex
  auth.status = 'signed-in'
  auth.mode = offline ? 'offline' : 'online'
  auth.permissions = ['projects.work_in_own']
  useWorkspaceStore().applySnapshot({
    session: { user: alex },
    users: [alex],
    projects: [
      { id: 'p-web', key: 'WEB', name: 'Customer Portal', memberIds: ['u-1'] },
      { id: 'p-pay', key: 'PAY', name: 'Payments API', memberIds: ['u-1'] },
    ],
    permissionsByProject: permissions,
  })
  return auth
}

beforeEach(async () => {
  vi.resetModules()
  ;({ useMeetingCache, MEETING_CACHE_ERRORS, OFFLINE_NO_DATA_MESSAGE, OFFLINE_EXPIRED_MESSAGE } = await import('./useMeetingCache.js'))
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date(NOW))
  ;({ useAuthStore } = await import('@/stores/authStore.js'))
  ;({ useWorkspaceStore } = await import('@/stores/workspaceStore.js'))
  const { createPinia, setActivePinia } = await import('pinia')
  setActivePinia(createPinia())
  platform.native = true
  vi.stubGlobal('localStorage', { getItem: () => null, setItem: () => {}, removeItem: () => {} })
  // Any request that slipped past the cache would show up here.
  vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new Error('no network in tests'))))
  for (const fn of Object.values(phone)) fn.mockReset()
  phone.keepMeetingSnapshot.mockResolvedValue(KEPT_AT)
  phone.readMeetingSnapshot.mockResolvedValue(null)
  phone.readMeetingSnapshots.mockResolvedValue([])
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('Meetings data in a browser', () => {
  it('asks the server as before and never touches the device', async () => {
    platform.native = false
    signIn()
    const cache = useMeetingCache()
    const req = request()
    expect(await cache.read(req)).toEqual({ data: decisions, cachedAt: null, fromCache: false, error: null })
    expect(req.fetch).toHaveBeenCalledTimes(1)
    expect(await cache.readAllKept({ resource: 'past' })).toEqual([])
    expect(cache.offline.value).toBe(false)
    expect(Object.values(phone).every((fn) => fn.mock.calls.length === 0)).toBe(true)
  })

  it('passes the server’s errors through, with nothing to fall back on', async () => {
    platform.native = false
    signIn()
    await expect(useMeetingCache().read(request({ fetch: () => Promise.reject(apiError(0)) }))).rejects.toMatchObject({ status: 0 })
    expect(phone.readMeetingSnapshot).not.toHaveBeenCalled()
  })
})

describe('Meetings data in the app, online', () => {
  it('answers from the server, then keeps the answer on the phone for this person', async () => {
    signIn()
    const req = request()
    expect(await useMeetingCache().read(req)).toEqual({ data: decisions, cachedAt: null, fromCache: false, error: null })
    await vi.waitFor(() => expect(phone.keepMeetingSnapshot).toHaveBeenCalledTimes(1))
    const [userId, kept, isCurrent] = phone.keepMeetingSnapshot.mock.calls[0]
    expect(userId).toBe('u-1')
    expect(kept).toEqual({ resource: 'decisions', scopeKey: 'p-web', projectId: 'p-web', payload: decisions })
    // Kept only while the same person is signed in.
    expect(isCurrent()).toBe(true)
    useAuthStore().user = { id: 'u-2', name: 'Priya' }
    expect(isCurrent()).toBe(false)
    expect(phone.readMeetingSnapshot).not.toHaveBeenCalled()
  })

  it('files an answer under the project it names when the request didn’t know it', async () => {
    signIn()
    const meeting = { id: 'mtg-web-review', projectId: 'p-web', title: 'Sprint review prep' }
    await useMeetingCache().read({
      resource: 'meeting',
      scopeKey: 'mtg-web-review',
      projectId: (answer) => answer.projectId,
      fetch: async () => meeting,
    })
    await vi.waitFor(() => expect(phone.keepMeetingSnapshot).toHaveBeenCalled())
    expect(phone.keepMeetingSnapshot.mock.calls[0][1]).toMatchObject({ projectId: 'p-web', payload: meeting })
  })

  it('keeps nothing of a project whose Meetings the person doesn’t see, or with no project', async () => {
    signIn()
    const cache = useMeetingCache()
    await cache.read(request({ scopeKey: 'p-pay', projectId: 'p-pay' }))
    await cache.read(request({ projectId: () => null }))
    await new Promise((resolve) => setTimeout(resolve, 10))
    expect(phone.keepMeetingSnapshot).not.toHaveBeenCalled()
  })

  it('never lets an older answer that arrives late replace a newer one kept', async () => {
    signIn()
    const cache = useMeetingCache()
    let answerFirst
    const first = cache.read(request({ fetch: () => new Promise((resolve) => (answerFirst = resolve)) }))
    const second = cache.read(request({ fetch: async () => ({ ...decisions, items: [] }) }))
    expect((await second).data.items).toEqual([])
    await vi.waitFor(() => expect(phone.keepMeetingSnapshot).toHaveBeenCalledTimes(1))
    answerFirst(decisions) // the older request answers last
    expect((await first).data).toEqual(decisions) // the page still gets it
    await new Promise((resolve) => setTimeout(resolve, 10))
    expect(phone.keepMeetingSnapshot).toHaveBeenCalledTimes(1)
    expect(phone.keepMeetingSnapshot.mock.calls[0][1].payload.items).toEqual([])
  })

  it('keeps answers that arrive in order, and each scope on its own', async () => {
    signIn()
    const cache = useMeetingCache()
    await cache.read(request())
    await cache.read(request({ fetch: async () => ({ ...decisions, items: [] }) }))
    // An older request of another scope is a different thing: kept.
    let answerOther
    const other = cache.read(request({ resource: 'templates', fetch: () => new Promise((resolve) => (answerOther = resolve)) }))
    await cache.read(request({ fetch: async () => decisions }))
    answerOther({ items: [] })
    await other
    await vi.waitFor(() => expect(phone.keepMeetingSnapshot).toHaveBeenCalledTimes(4))
    expect(phone.keepMeetingSnapshot.mock.calls.map((call) => call[1].resource)).toEqual(['decisions', 'decisions', 'decisions', 'templates'])
  })

  it('keeps nothing of an answer asked not to be kept, and still falls back on the copy kept', async () => {
    signIn()
    const cache = useMeetingCache()
    expect((await cache.read(request({ keep: false }))).data).toEqual(decisions)
    await new Promise((resolve) => setTimeout(resolve, 10))
    expect(phone.keepMeetingSnapshot).not.toHaveBeenCalled()
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: decisions, cachedAt: KEPT_AT })
    const fallback = await cache.read(request({ keep: false, fetch: () => Promise.reject(apiError(0)) }))
    expect(fallback).toMatchObject({ data: keptDecisions, fromCache: true })
  })

  it('keeps nothing when the answer doesn’t say its project, and still answers', async () => {
    signIn()
    const req = request({
      projectId: () => {
        throw new TypeError('no projectId in a malformed answer')
      },
    })
    expect((await useMeetingCache().read(req)).data).toEqual(decisions)
    await new Promise((resolve) => setTimeout(resolve, 10))
    expect(phone.keepMeetingSnapshot).not.toHaveBeenCalled()
  })

  it('with nobody signed in, asks the server and keeps nothing', async () => {
    signIn()
    useAuthStore().user = null
    const req = request()
    expect((await useMeetingCache().read(req)).data).toEqual(decisions)
    await new Promise((resolve) => setTimeout(resolve, 10))
    expect(Object.values(phone).every((fn) => fn.mock.calls.length === 0)).toBe(true)
  })

  it('still answers when keeping fails, only noting it', async () => {
    signIn()
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    phone.keepMeetingSnapshot.mockRejectedValue(Object.assign(new Error('disk full'), { code: 'query_failed' }))
    expect((await useMeetingCache().read(request())).data).toEqual(decisions)
    await vi.waitFor(() => expect(warn).toHaveBeenCalled())
  })

  it('keeps nothing when the request fails, so the copy kept before stays', async () => {
    signIn()
    const cache = useMeetingCache()
    for (const error of [apiError(403, 'forbidden'), apiError(404), apiError(500), apiError(0)]) {
      await expect(cache.read(request({ fetch: () => Promise.reject(error) }))).rejects.toBe(error)
    }
    await new Promise((resolve) => setTimeout(resolve, 10))
    expect(phone.keepMeetingSnapshot).not.toHaveBeenCalled()
  })

  it('shows the copy kept when the server can’t be reached at all, with the error', async () => {
    signIn()
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: decisions, cachedAt: KEPT_AT })
    const cache = useMeetingCache()
    for (const error of [apiError(0), apiError(0, 'timeout')]) {
      expect(await cache.read(request({ fetch: () => Promise.reject(error) }))).toEqual({
        data: keptDecisions,
        cachedAt: KEPT_AT,
        fromCache: true,
        error,
      })
    }
    expect(phone.readMeetingSnapshot.mock.calls[0][1]).toMatchObject({ resource: 'decisions', scopeKey: 'p-web' })
  })

  it('doesn’t fall back on a copy too old to show: the server’s error stands', async () => {
    signIn()
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: decisions, cachedAt: '2026-12-01T08:00:00.000Z' })
    const unreachable = apiError(0)
    await expect(useMeetingCache().read(request({ fetch: () => Promise.reject(unreachable) }))).rejects.toBe(unreachable)
  })

  it('never keeps an answer for someone who signed out or was replaced while it was on its way', async () => {
    const auth = signIn()
    const cache = useMeetingCache()
    let answer
    const reading = cache.read(request({ fetch: () => new Promise((resolve) => (answer = resolve)) }))
    auth.user = bea // someone else signed in meanwhile
    answer(decisions)
    await reading
    await vi.waitFor(() => expect(phone.keepMeetingSnapshot).toHaveBeenCalled())
    const [userId, , isCurrent] = phone.keepMeetingSnapshot.mock.calls[0]
    // Asked for Alex, and refused by withLocalData: Alex isn't the one signed in.
    expect([userId, isCurrent()]).toEqual(['u-1', false])
  })

  it('never hides the server’s refusals behind an old copy', async () => {
    signIn()
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: decisions, cachedAt: KEPT_AT })
    const forbidden = apiError(403, 'forbidden')
    await expect(useMeetingCache().read(request({ fetch: () => Promise.reject(forbidden) }))).rejects.toBe(forbidden)
    expect(phone.readMeetingSnapshot).not.toHaveBeenCalled()
  })
})

describe('Meetings data in the app, offline', () => {
  it('answers from the phone with when it was kept, and asks the server nothing', async () => {
    signIn({ offline: true })
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: decisions, cachedAt: KEPT_AT })
    const cache = useMeetingCache()
    const req = request()
    expect(cache.offline.value).toBe(true)
    expect(await cache.read(req)).toEqual({ data: keptDecisions, cachedAt: KEPT_AT, fromCache: true, error: null })
    expect(req.fetch).not.toHaveBeenCalled()
    expect(globalThis.fetch).not.toHaveBeenCalled()
    expect(phone.keepMeetingSnapshot).not.toHaveBeenCalled()
    const [userId, asked, isCurrent] = phone.readMeetingSnapshot.mock.calls[0]
    expect([userId, asked.resource, asked.scopeKey, isCurrent()]).toEqual(['u-1', 'decisions', 'p-web', true])
  })

  it('says the page has to be opened online once when nothing was kept', async () => {
    signIn({ offline: true })
    const req = request()
    await expect(useMeetingCache().read(req)).rejects.toMatchObject({
      code: MEETING_CACHE_ERRORS.OFFLINE_NO_DATA,
      message: OFFLINE_NO_DATA_MESSAGE,
    })
    expect(req.fetch).not.toHaveBeenCalled()
    expect(globalThis.fetch).not.toHaveBeenCalled()
  })

  it('doesn’t show a copy of a project whose Meetings the person no longer sees', async () => {
    signIn({ offline: true, permissions: { 'p-web': ['projects.view'] } })
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: decisions, cachedAt: KEPT_AT })
    await expect(useMeetingCache().read(request())).rejects.toMatchObject({ code: MEETING_CACHE_ERRORS.OFFLINE_NOT_ALLOWED })
  })

  it('never shows a copy kept 7 days ago or more, or kept at a time that can’t be trusted', async () => {
    signIn({ offline: true })
    const cache = useMeetingCache()
    const keptAt = (cachedAt) => phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: decisions, cachedAt })
    keptAt('2026-12-04T09:00:01.000Z') // 6 days 23:59:59 ago
    expect((await cache.read(request())).fromCache).toBe(true)
    for (const cachedAt of ['2026-12-04T09:00:00.000Z', '2026-11-20T09:00:00.000Z', null, undefined, 'not a time', '2026-12-12T09:00:00.000Z']) {
      keptAt(cachedAt)
      await expect(cache.read(request())).rejects.toMatchObject({
        code: MEETING_CACHE_ERRORS.OFFLINE_EXPIRED,
        message: OFFLINE_EXPIRED_MESSAGE,
      })
    }
    expect(globalThis.fetch).not.toHaveBeenCalled()
  })

  it('doesn’t show a copy with no project, or of a project no longer in the workspace kept', async () => {
    signIn({ offline: true })
    const cache = useMeetingCache()
    for (const projectId of [null, undefined, '', 'p-gone']) {
      phone.readMeetingSnapshot.mockResolvedValue({ projectId, payload: decisions, cachedAt: KEPT_AT })
      await expect(cache.read(request())).rejects.toMatchObject({ code: MEETING_CACHE_ERRORS.OFFLINE_NOT_ALLOWED })
    }
  })

  it('reads only for the person signed in, and stops reading for them once someone else is', async () => {
    const auth = signIn({ offline: true })
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: decisions, cachedAt: KEPT_AT })
    await useMeetingCache().read(request())
    const [userId, , isCurrent] = phone.readMeetingSnapshot.mock.calls[0]
    expect([userId, isCurrent()]).toEqual(['u-1', true])
    auth.user = bea
    expect(isCurrent()).toBe(false) // withLocalData refuses: nothing of Alex's is read for Bea
  })

  it('says the saved data couldn’t be loaded when the phone’s database fails', async () => {
    signIn({ offline: true })
    vi.spyOn(console, 'error').mockImplementation(() => {})
    vi.spyOn(console, 'warn').mockImplementation(() => {})
    phone.readMeetingSnapshot.mockRejectedValue(Object.assign(new Error('locked'), { code: 'query_failed' }))
    await expect(useMeetingCache().read(request())).rejects.toThrow('Saved data could not be loaded. Try reopening the application.')
    phone.readMeetingSnapshot.mockRejectedValue(Object.assign(new Error('signed out'), { code: 'signed_out' }))
    await expect(useMeetingCache().read(request())).rejects.toMatchObject({ code: 'signed_out' })
  })

  it('lists every kept answer of a kind, leaving out projects whose Meetings the person no longer sees', async () => {
    signIn({ offline: true })
    phone.readMeetingSnapshots.mockResolvedValue([
      { scopeKey: 'p-web|latest', projectId: 'p-web', payload: { items: [] }, cachedAt: KEPT_AT },
      { scopeKey: 'p-pay|latest', projectId: 'p-pay', payload: { items: [] }, cachedAt: KEPT_AT },
    ])
    expect((await useMeetingCache().readAllKept({ resource: 'past' })).map((row) => row.scopeKey)).toEqual(['p-web|latest'])
    expect(phone.readMeetingSnapshots.mock.calls[0][1]).toEqual({ resource: 'past', projectId: undefined })
  })

  it('leaves out kept answers too old to show, or with no time kept', async () => {
    signIn({ offline: true })
    phone.readMeetingSnapshots.mockResolvedValue([
      { scopeKey: 'p-web|latest', projectId: 'p-web', payload: { items: [] }, cachedAt: KEPT_AT },
      { scopeKey: 'p-web|2026-11-01', projectId: 'p-web', payload: { items: [] }, cachedAt: '2026-11-30T08:00:00.000Z' },
      { scopeKey: 'p-web|2026-10-01', projectId: 'p-web', payload: { items: [] }, cachedAt: null },
    ])
    expect((await useMeetingCache().readAllKept({ resource: 'past' })).map((row) => row.scopeKey)).toEqual(['p-web|latest'])
  })
})

describe('Meetings data: requests that aren’t Meetings answers', () => {
  it('refuses an unregistered kind or a missing scope before anything happens', async () => {
    signIn()
    const cache = useMeetingCache()
    const req = request({ resource: 'tasks' })
    await expect(cache.read(req)).rejects.toThrow(TypeError)
    await expect(cache.read(request({ scopeKey: ' ' }))).rejects.toThrow(TypeError)
    await expect(cache.readAllKept({ resource: 'tasks' })).rejects.toThrow(TypeError)
    expect(req.fetch).not.toHaveBeenCalled()
    expect(Object.values(phone).every((fn) => fn.mock.calls.length === 0)).toBe(true)
  })

  it('online, with readAllKept, asks the phone nothing (the pages ask the server)', async () => {
    signIn()
    expect(await useMeetingCache().readAllKept({ resource: 'past' })).toEqual([])
    expect(phone.readMeetingSnapshots).not.toHaveBeenCalled()
  })
})
