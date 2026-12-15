import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createLocalDatabase } from '@/offline/database.js'
import { nodeSqliteAvailable, openNodeSqlite } from '@/offline/nodeSqliteDriver.js'

// Meetings kept ahead of time end to end: the real prefetch, page loaders, cache and repository on a
// real local database (Node's SQLite). Only the server (the services) and the phone's keystore are faked.
const sqlite = await nodeSqliteAvailable()
const SERVER = 'https://devflow.acme.com'

const phone = vi.hoisted(() => ({ db: null, items: new Map() }))
vi.mock('@/offline/localDatabase.js', () => ({
  get localDatabase() {
    return phone.db
  },
}))
vi.mock('./secureStorage.js', () => ({
  loadSecureStorage: async () => ({
    getItem: async (key) => (phone.items.has(key) ? phone.items.get(key) : null),
    setItem: async (key, value) => void phone.items.set(key, value),
    removeItem: async (key) => void phone.items.delete(key),
  }),
}))
vi.mock('./deviceLock.js', async (importOriginal) => ({
  ...(await importOriginal()),
  deviceLock: { isSecure: async () => true, verify: async () => {} },
}))
vi.mock('./platform.js', () => ({ apiBaseUrl: () => SERVER, isNativeApp: () => true }))

const server = vi.hoisted(() => ({
  meetings: {
    fetchProjectMeetings: vi.fn(),
    fetchMeeting: vi.fn(),
    fetchPastMeetings: vi.fn(),
    fetchMeetingWorkItems: vi.fn(),
    fetchMeetingAttachments: vi.fn(),
    fetchMeetingHistory: vi.fn(),
  },
  decisions: { fetchDecisions: vi.fn() },
  templates: { fetchMeetingTemplates: vi.fn() },
  minutes: { fetchMinutesOverview: vi.fn(), fetchMinutes: vi.fn(), fetchMinutesRevision: vi.fn() },
  workflows: { fetchStandup: vi.fn(), fetchBugReview: vi.fn(), fetchSprintReview: vi.fn() },
}))
vi.mock('@/services/meetingService.js', () => server.meetings)
vi.mock('@/services/decisionService.js', () => server.decisions)
vi.mock('@/services/meetingTemplateService.js', () => server.templates)
vi.mock('@/services/meetingMinutesService.js', () => server.minutes)
vi.mock('@/services/meetingWorkflowService.js', () => server.workflows)

const alex = { id: 'u-1', name: 'Alex Rivera' }
const MINUTE = 60_000
const standup = {
  id: 'mtg-standup',
  projectId: 'p-web',
  title: 'Daily standup',
  meetingType: 'standup',
  startsAt: '2026-11-02T01:30:00.000Z',
  timeZone: 'Asia/Manila',
  repeat: 'weekdays',
  durationMinutes: 15,
  cancelledAt: null,
  occurrences: ['2026-12-14T01:30:00.000Z'],
}
const attachments = {
  meetingId: 'mtg-standup',
  canUpload: true,
  attachments: [
    {
      id: 'ma-1',
      meetingId: 'mtg-standup',
      name: 'Board.png',
      size: 2048,
      uploadedById: 'u-1',
      createdAt: '2026-12-10T02:00:00.000Z',
      url: '/api/meeting-attachments/ma-1',
      downloadUrl: '/api/meeting-attachments/ma-1?download=true',
      preview: 'image',
      canDelete: true,
    },
  ],
}
const decisionLog = { projectId: 'p-web', items: [{ id: 'dec-1', number: 1, title: 'Ship weekly', canEdit: true }], total: 1, truncated: false, canManage: true }

function answerEverything() {
  server.meetings.fetchProjectMeetings.mockResolvedValue([standup])
  server.meetings.fetchMeeting.mockResolvedValue(standup)
  server.meetings.fetchPastMeetings.mockResolvedValue({ items: [], nextBefore: null })
  server.meetings.fetchMeetingWorkItems.mockResolvedValue([{ taskId: 't-1', key: 'WEB-1', title: 'Fix login' }])
  server.meetings.fetchMeetingAttachments.mockResolvedValue(attachments)
  server.meetings.fetchMeetingHistory.mockResolvedValue({ entries: [{ id: 'a-1', action: 'scheduled' }], nextCursor: 'c-1' })
  server.decisions.fetchDecisions.mockResolvedValue(decisionLog)
  server.templates.fetchMeetingTemplates.mockResolvedValue({ items: [] })
  server.minutes.fetchMinutesOverview.mockResolvedValue({
    meetingId: 'mtg-standup',
    canWrite: true,
    canManage: true,
    dates: [
      { date: '2026-12-09', minutes: { id: 'mm-0' }, files: [] },
      { date: '2026-12-10', minutes: { id: 'mm-1' }, files: [] },
      { date: '2026-12-11', minutes: null, files: [] },
    ],
  })
  server.minutes.fetchMinutes.mockResolvedValue({ id: 'mm-1', date: '2026-12-10', files: [], permissions: { canEdit: true } })
  server.workflows.fetchStandup.mockResolvedValue({ date: '2026-12-11', canSubmit: true, canSeeAll: true, updates: [] })
}

let createMeetingPrefetch, useAuthStore, useWorkspaceStore, offlineMeetings, useMeetingsPageData
let time

async function signIn() {
  const auth = useAuthStore()
  const workspace = useWorkspaceStore()
  auth.user = alex
  auth.status = 'signed-in'
  auth.mode = 'online'
  auth.permissions = []
  workspace.applySnapshot({
    session: { user: alex },
    users: [alex],
    projects: [
      { id: 'p-web', key: 'WEB', name: 'Customer Portal', memberIds: ['u-1'] },
      { id: 'p-pay', key: 'PAY', name: 'Payments API', memberIds: ['u-1'] },
    ],
    permissionsByProject: {
      'p-web': ['projects.view', 'meetings.view', 'meetings.manage'],
      'p-pay': ['projects.view'], // no Meetings here
    },
  })
  // What the server just confirmed (not the offline snapshot).
  workspace.loadedAt = Date.now()
  workspace.loadedFor = 'u-1'
  auth.lastVerifiedAt = Date.now()
  return { auth, workspace }
}

const rows = async () =>
  phone.db.query('SELECT user_id, resource, scope_key, project_id, payload, cached_at FROM meeting_snapshots ORDER BY resource, scope_key')
const row = async (resource, scopeKey = 'mtg-standup') => (await rows()).find((r) => r.resource === resource && r.scope_key === scopeKey)
/** Everything a run asks for is kept in the background: wait until it's all written. */
const keptCount = async (count) => vi.waitFor(async () => expect((await rows()).length).toBe(count), { timeout: 3000 })

beforeEach(async () => {
  phone.db = createLocalDatabase(() => openNodeSqlite())
  phone.items.clear()
  vi.resetModules()
  ;({ createMeetingPrefetch } = await import('./meetingPrefetch.js'))
  offlineMeetings = await import('./offlineMeetings.js')
  ;({ useMeetingsPageData } = await import('@/composables/useMeetingsPageData.js'))
  ;({ useAuthStore } = await import('@/stores/authStore.js'))
  ;({ useWorkspaceStore } = await import('@/stores/workspaceStore.js'))
  const { createPinia, setActivePinia } = await import('pinia')
  setActivePinia(createPinia())
  vi.stubGlobal('localStorage', { getItem: () => null, setItem: () => {}, removeItem: () => {} })
  vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new Error('no network in tests'))))
  for (const group of Object.values(server)) for (const fn of Object.values(group)) fn.mockReset()
  answerEverything()
  time = Date.now()
  vi.spyOn(console, 'warn').mockImplementation(() => {})
})
afterEach(() => {
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

const newPrefetch = (auth, workspace) => createMeetingPrefetch(auth, workspace, { now: () => time })
// What one run keeps for p-web and its standup: 4 of the project, 7 of the meeting.
const ONE_RUN = 11

describe.skipIf(!sqlite)('meetings kept ahead of time, end to end (Step 7)', () => {
  it('keeps what the server sent for the projects it allows, sanitized, for this person only', async () => {
    const { auth, workspace } = await signIn()
    expect(await newPrefetch(auth, workspace).maybeRun()).toMatchObject({ stopped: false, skipped: 0 })
    await keptCount(ONE_RUN)
    const kept = await rows()
    expect(kept.map((r) => `${r.resource}|${r.scope_key}`)).toEqual([
      'attachments|mtg-standup',
      'decisions|p-web',
      'history|mtg-standup',
      'meeting|mtg-standup',
      'meetings|p-web',
      'minutes|mtg-standup|2026-12-10',
      'minutes_overview|mtg-standup',
      'past|p-web|latest',
      'standup|mtg-standup|today',
      'templates|p-web',
      'work_items|mtg-standup',
    ])
    expect(kept.every((r) => r.user_id === 'u-1' && r.project_id === 'p-web')).toBe(true)
    // Nothing of a project without meetings.view was asked for.
    expect(server.meetings.fetchProjectMeetings.mock.calls.map(([projectId]) => projectId)).toEqual(['p-web'])
    // Attachments: metadata only.
    const [file] = JSON.parse((await row('attachments')).payload).attachments
    expect(file).toMatchObject({ name: 'Board.png', size: 2048, url: null, downloadUrl: null, preview: null, canDelete: false })
    // The unfiltered log; minutes only of the newest date with minutes; never a revision.
    expect(server.decisions.fetchDecisions).toHaveBeenCalledWith('p-web', {})
    expect(server.minutes.fetchMinutes.mock.calls).toEqual([['mtg-standup', '2026-12-10']])
    expect(server.minutes.fetchMinutesRevision).not.toHaveBeenCalled()
    expect(kept.some((r) => r.resource === 'minutes_revision' || r.scope_key === 'mtg-standup|2026-12-09')).toBe(false)
  })

  it('a failed request keeps the copy kept before; a successful one replaces its copy', async () => {
    const { auth, workspace } = await signIn()
    const prefetch = newPrefetch(auth, workspace)
    await prefetch.maybeRun()
    await keptCount(ONE_RUN)
    const workItemsBefore = await row('work_items')
    const historyBefore = await row('history')

    time += 15 * MINUTE
    server.meetings.fetchMeetingWorkItems.mockRejectedValue(Object.assign(new Error('Server error'), { status: 500 }))
    server.meetings.fetchMeetingHistory.mockResolvedValue({ entries: [{ id: 'a-2', action: 'renamed' }], nextCursor: null })
    expect(await prefetch.maybeRun()).toMatchObject({ skipped: 1, stopped: false })
    await vi.waitFor(async () => expect(JSON.parse((await row('history')).payload).entries[0].id).toBe('a-2'))
    expect(await row('work_items')).toEqual(workItemsBefore)
    expect((await row('history')).cached_at >= historyBefore.cached_at).toBe(true)
  })

  it('an answer too large to keep leaves the copy kept before', async () => {
    const { auth, workspace } = await signIn()
    const prefetch = newPrefetch(auth, workspace)
    await prefetch.maybeRun()
    await keptCount(ONE_RUN)
    const before = await row('attachments')

    time += 15 * MINUTE
    server.meetings.fetchMeetingAttachments.mockResolvedValue({
      ...attachments,
      attachments: [{ ...attachments.attachments[0], name: 'x'.repeat(2_100_000) }],
    })
    server.meetings.fetchMeetingHistory.mockResolvedValue({ entries: [], nextCursor: null })
    await prefetch.maybeRun()
    await vi.waitFor(async () => expect(JSON.parse((await row('history')).payload).entries).toEqual([]))
    expect(await row('attachments')).toEqual(before)
    expect(console.warn).toHaveBeenCalledWith('Meetings: not kept on this phone:', 'too_large', expect.any(String))
  })

  it('a filtered Decision Log asked for later never replaces the whole one kept', async () => {
    const { auth, workspace } = await signIn()
    await newPrefetch(auth, workspace).maybeRun()
    await keptCount(ONE_RUN)
    server.decisions.fetchDecisions.mockResolvedValue({ ...decisionLog, items: [], total: 0 })
    await useMeetingsPageData().loadDecisions('p-web', { q: 'nothing matches' })
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(JSON.parse((await row('decisions', 'p-web')).payload)).toEqual(decisionLog)
  })

  it('offline: no request, nothing removed or rewritten, and the copies are still read', async () => {
    const { auth, workspace } = await signIn()
    await newPrefetch(auth, workspace).maybeRun()
    await keptCount(ONE_RUN)
    const before = await rows()
    for (const group of Object.values(server)) for (const fn of Object.values(group)) fn.mockClear()

    auth.mode = 'offline'
    time += 60 * MINUTE
    expect(await newPrefetch(auth, workspace).maybeRun()).toBeNull()
    expect(Object.values(server).every((group) => Object.values(group).every((fn) => fn.mock.calls.length === 0))).toBe(true)
    expect(await rows()).toEqual(before)
    // The page reads them (read-only), and reading doesn't make them newer.
    const list = await useMeetingsPageData().loadUpcoming('p-web', { from: new Date(), to: new Date(Date.now() + 14 * 86_400_000) })
    expect(list).toMatchObject({ fromCache: true })
    expect(await rows()).toEqual(before)
  })

  it('a copy too old stays hidden until the server answers again, then it’s replaced', async () => {
    const { auth, workspace } = await signIn()
    const old = new Date(Date.now() - 10 * 86_400_000).toISOString()
    await phone.db.run(
      'INSERT INTO meeting_snapshots (workspace, user_id, resource, scope_key, project_id, payload, cached_at) VALUES (?, ?, ?, ?, ?, ?, ?)',
      [SERVER, 'u-1', 'templates', 'p-web', 'p-web', '{"items":[{"id":"mt-old"}]}', old],
    )
    auth.mode = 'offline'
    await expect(useMeetingsPageData().loadTemplates('p-web')).rejects.toMatchObject({ code: 'offline_expired' })
    expect((await row('templates', 'p-web')).cached_at).toBe(old) // reading never made it newer

    auth.mode = 'online'
    await newPrefetch(auth, workspace).maybeRun()
    await keptCount(ONE_RUN)
    const fresh = await row('templates', 'p-web')
    expect(fresh.cached_at > old).toBe(true)
    expect(JSON.parse(fresh.payload)).toEqual({ items: [] })
  })

  it('another person never reads what was kept for Alex', async () => {
    const { auth, workspace } = await signIn()
    await newPrefetch(auth, workspace).maybeRun()
    await keptCount(ONE_RUN)
    expect(await offlineMeetings.readMeetingSnapshot('u-2', { resource: 'meetings', scopeKey: 'p-web' })).toBeNull()
  })
})
