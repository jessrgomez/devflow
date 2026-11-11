import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createLocalDatabase } from '@/offline/database.js'
import { nodeSqliteAvailable, openNodeSqlite } from '@/offline/nodeSqliteDriver.js'

const sqlite = await nodeSqliteAvailable()
const SERVER = 'https://devflow.acme.com'

// The phone: a real local database (Node's SQLite); secure storage and the screen lock faked.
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

const T0 = '2026-11-10T08:00:00.000Z'
const summary = (id, extra = {}) => ({
  id, key: `WEB-${id.slice(2)}`, projectId: 'p-web', title: `Bug ${id}`, status: 'open', severity: 'major',
  priority: 'medium', assigneeId: null, reporterId: 'u-2', createdAt: T0, updatedAt: T0, ...extra,
})
const full = (id, extra = {}) => ({
  ...summary(id), description: 'It breaks', boardStatus: 'todo', stepsToReproduce: '1. Open', expectedResult: 'Works',
  actualResult: 'Breaks', environment: null, browserDevice: '', qaTesterId: null, relatedTask: null, reopenCount: 0,
  attachments: [], availableActions: [], canEdit: true, ...extra,
})
const input = {
  title: 'Crash on save', description: '', stepsToReproduce: '1. Save', expectedResult: 'Saved', actualResult: 'Crash',
  severity: 'critical', priority: 'high', environment: null, browserDevice: '', assigneeId: null, relatedTaskId: null,
}
const count = async (table) => (await phone.db.query(`SELECT COUNT(*) AS n FROM ${table}`))[0].n

let bugs
let tasks
let session
beforeEach(async () => {
  phone.db = createLocalDatabase(() => openNodeSqlite())
  phone.items.clear()
  vi.resetModules() // a fresh order queue per test
  session = await import('./offlineSession.js')
  bugs = await import('./offlineBugs.js')
  tasks = await import('./offlineTasks.js')
})

describe.skipIf(!sqlite)('Issues & Bugs on the phone (Step 6)', () => {
  it('keeps pages as they come, and forgets bugs only after a whole list', async () => {
    await bugs.cacheBugList('u-1', [summary('t-1'), summary('t-2'), summary('t-9', { projectId: 'p-api', key: 'API-9' })])
    // A page (not the whole list) never forgets anything.
    await bugs.cacheBugList('u-1', [summary('t-3')])
    expect((await bugs.readBugs('u-1', ['p-web'])).bugs.map((b) => b.id).sort()).toEqual(['t-1', 't-2', 't-3', 't-9'])
    expect((await bugs.readBugs('u-1', ['p-web'])).syncedAt).toEqual({})

    // t-2 has a change waiting: it stays even though the server's whole list no longer has it.
    await bugs.cacheBug('u-1', full('t-2'))
    await bugs.saveBugChange('u-1', 't-2', { title: 'Mine' })
    const keptAt = await bugs.cacheBugList('u-1', [summary('t-1', { status: 'triaged' })], { completeFor: ['p-web'] })
    const saved = await bugs.readBugs('u-1', ['p-web', 'p-api'])
    expect(saved.bugs.map((b) => [b.id, b.status]).sort()).toEqual([['t-1', 'triaged'], ['t-2', 'open'], ['t-9', 'open']])
    expect(saved.syncedAt).toEqual({ 'p-web': keptAt })
    expect(saved.operations.map((op) => [op.entity, op.entityId])).toEqual([['bug', 't-2']])
    // Someone else's data on the same phone: none of it.
    expect((await bugs.readBugs('u-6', ['p-web'])).bugs).toEqual([])
  })

  it('a whole list doesn’t forget a bug kept while it was being read', async () => {
    await bugs.cacheBugList('u-1', [summary('t-1'), summary('t-2')], { completeFor: ['p-web'] })
    await new Promise((resolve) => setTimeout(resolve, 5))
    const since = new Date().toISOString() // the list is asked for
    await new Promise((resolve) => setTimeout(resolve, 5))
    await bugs.cacheBug('u-1', full('t-7')) // opened while the list was read (reported after its last page)
    await bugs.cacheBugList('u-1', [summary('t-1')], { completeFor: ['p-web'], since })
    expect((await bugs.readBugs('u-1', ['p-web'])).bugs.map((b) => b.id).sort()).toEqual(['t-1', 't-7'])
  })

  it('keeps a bug’s details when only its summary arrives later', async () => {
    await bugs.cacheBug('u-1', full('t-1'))
    await bugs.cacheBugList('u-1', [summary('t-1', { status: 'triaged', updatedAt: '2026-11-11T07:00:00.000Z' })])
    const { bug } = await bugs.readBug('u-1', 'web-1')
    expect(bug).toMatchObject({ status: 'triaged', stepsToReproduce: '1. Open', detailUpdatedAt: T0 })
    expect(await bugs.readBug('u-1', 'WEB-404')).toEqual({ bug: null, operation: null })
  })

  it('saves reports, edits and steps in the queue only; they are still there after a restart', async () => {
    await bugs.cacheBug('u-1', full('t-1'))
    const draft = await bugs.saveBugDraft('u-1', { projectId: 'p-web', input })
    expect(draft).toMatchObject({ entity: 'bug', operation: 'create', entityId: expect.stringMatching(/^local-/) })

    await bugs.saveBugChange('u-1', 't-1', { severity: 'critical' })
    const { operation, server } = await bugs.saveBugStep('u-1', 't-1', { action: 'triage', note: 'Confirmed' })
    expect(server).toMatchObject({ status: 'open', severity: 'major' }) // the server's copy is untouched
    expect(operation.payload).toMatchObject({
      baseStatus: 'open', baseUpdatedAt: T0, changes: { severity: 'critical' },
      transitions: [{ id: expect.stringMatching(/^[0-9a-f-]{36}$/), action: 'triage', note: 'Confirmed', from: 'open', to: 'triaged' }],
    })

    vi.resetModules()
    const restarted = await import('./offlineBugs.js')
    const key = `DRAFT-${draft.entityId.slice(6, 14).toUpperCase()}`
    expect((await restarted.readBug('u-1', key)).operation).toMatchObject({ id: draft.id, operation: 'create' })
    expect((await restarted.readBug('u-1', 'WEB-1')).operation.payload.transitions).toHaveLength(1)
    expect((await restarted.pendingBugOperations('u-1')).map((op) => op.operation)).toEqual(['create', 'update'])
    expect((await restarted.readBug('u-1', 'WEB-1')).bug.status).toBe('open')
  })

  it('refuses a step that doesn’t fit, and a bug or report that isn’t on the phone, changing nothing', async () => {
    await bugs.cacheBug('u-1', full('t-1'))
    await expect(bugs.saveBugStep('u-1', 't-1', { action: 'start' })).rejects.toMatchObject({ code: 'invalid_step' })
    await expect(bugs.saveBugStep('u-1', 't-1', { action: 'close' })).rejects.toMatchObject({ code: 'invalid_step' })
    await expect(bugs.saveBugChange('u-1', 't-404', { title: 'x' })).rejects.toMatchObject({ code: 'not_found' })
    await expect(bugs.saveBugChange('u-1', 'local-gone', { title: 'x' })).rejects.toMatchObject({ code: 'not_found' })
    const draft = await bugs.saveBugDraft('u-1', { projectId: 'p-web', input })
    await expect(bugs.saveBugStep('u-1', draft.entityId, { action: 'triage' })).rejects.toMatchObject({ code: 'invalid_step' })
    expect(await count('pending_operations')).toBe(1)
  })

  it('offers the tasks on the phone, drafts included, as a report’s related task; and locks the board too', async () => {
    const task = { id: 't-5', key: 'WEB-5', projectId: 'p-web', type: 'story', status: 'todo', title: 'Checkout', assigneeId: 'u-1', updatedAt: T0 }
    const bugTask = { ...task, id: 't-6', key: 'WEB-6', type: 'bug' }
    await tasks.cacheAssignedTasks('u-1', [task, bugTask])
    const draftTask = await tasks.saveTaskDraft('u-1', {
      projectId: 'p-web', input: { title: 'New flow', type: 'task', status: 'todo', priority: 'low', assigneeId: 'u-1' },
    })
    const related = await bugs.readRelatedTasks('u-1', 'p-web')
    expect(related.map((t) => [t.id, t.localDraft])).toEqual([['t-5', false], [draftTask.entityId, true]])
    expect(await bugs.readRelatedTasks('u-1', 'p-api')).toEqual([])

    // A report naming the draft task keeps its local id (Step 8 swaps in the server's).
    const report = await bugs.saveBugDraft('u-1', { projectId: 'p-web', input: { ...input, relatedTaskId: draftTask.entityId } })
    expect(report.payload.input.relatedTaskId).toBe(draftTask.entityId)
    // My Tasks and the board read bug changes too, to lock those bugs online.
    expect((await tasks.pendingTaskOperations('u-1')).map((op) => op.entity)).toEqual(['task', 'bug'])
  })

  it('after an online check, forgets bugs of projects whose Issues & Bugs the person no longer sees', async () => {
    await bugs.cacheBugList('u-1', [summary('t-1'), summary('t-9', { projectId: 'p-api', key: 'API-9' }), summary('t-8', { projectId: 'p-api', key: 'API-8' })])
    await bugs.cacheBugList('u-1', [], { completeFor: ['p-api'] })
    await bugs.cacheBug('u-1', full('t-8', { projectId: 'p-api', key: 'API-8' }))
    await bugs.saveBugChange('u-1', 't-8', { title: 'Mine' })
    await session.afterOnlineCheck({
      verifiedAt: Date.now(),
      session: { user: { id: 'u-1' } },
      users: [],
      projects: [{ id: 'p-web' }, { id: 'p-api' }],
      permissionsByProject: { 'p-web': ['projects.view', 'bugs.view'], 'p-api': ['projects.view'] },
      workspaceName: 'Acme',
    })
    const saved = await bugs.readBugs('u-1', ['p-api'])
    // t-9 went; t-8 stays while its change waits (the server decides on it when it's sent).
    expect(saved.bugs.map((b) => b.id).sort()).toEqual(['t-1', 't-8'])
    expect(saved.syncedAt).toEqual({})
  })

  it('signing out deletes the bugs and their changes, and nothing is read or saved afterwards', async () => {
    await bugs.cacheBug('u-1', full('t-1'))
    await bugs.saveBugDraft('u-1', { projectId: 'p-web', input })
    await session.afterSignOut()
    expect([await count('bugs'), await count('pending_operations')]).toEqual([0, 0])
    await expect(bugs.saveBugDraft('u-1', { projectId: 'p-web', input })).rejects.toMatchObject({ code: 'signed_out' })
    await expect(bugs.readBugs('u-1', [])).rejects.toMatchObject({ code: 'signed_out' })
  })

  it('another person signing in removes the previous person’s bugs and reports; a stale save is refused', async () => {
    let signedIn = 'u-1'
    const isCurrent = () => signedIn === 'u-1'
    await bugs.cacheBug('u-1', full('t-1'), isCurrent)
    await bugs.saveBugDraft('u-1', { projectId: 'p-web', input }, isCurrent)
    signedIn = 'u-6'
    await expect(bugs.saveBugChange('u-1', 't-1', { title: 'x' }, isCurrent)).rejects.toMatchObject({ code: 'signed_out' })
    await session.afterSignIn('u-6')
    expect([await count('bugs'), await count('pending_operations')]).toEqual([0, 0])
  })
})
