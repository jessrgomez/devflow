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
const testCase = (id, extra = {}) => ({
  id, key: `TC-${id.slice(3)}`, projectId: 'p-web', suite: 'Checkout', title: `Case ${id}`, priority: 'high', taskId: null,
  preconditions: '', steps: [{ action: 'Open', expected: 'Opens' }], createdById: 'u-2', createdAt: T0, updatedAt: T0, ...extra,
})
const result = (id, caseId, extra = {}) => ({
  id, testCaseId: caseId, projectId: 'p-web', status: 'passed', notes: '', evidence: [], bugTaskId: null,
  retestOfResultId: null, executedById: 'u-2', executedAt: T0, ...extra,
})
const task = (id, extra = {}) => ({ id, key: `WEB-${id.slice(2)}`, projectId: 'p-web', type: 'task', status: 'todo', title: id, assigneeId: 'u-3', updatedAt: T0, ...extra })
const qaData = (extra = {}) => ({ testCases: [testCase('tc-1'), testCase('tc-2')], results: [result('r-1', 'tc-1')], tasks: [task('t-1'), task('t-8', { type: 'bug' })], ...extra })
const count = async (table) => (await phone.db.query(`SELECT COUNT(*) AS n FROM ${table}`))[0].n
const failed = { status: 'failed', notes: 'Error 500', links: [], handoff: { type: 'create', title: 'Checkout fails', priority: 'high', assigneeId: null } }

let qa
let session
beforeEach(async () => {
  phone.db = createLocalDatabase(() => openNodeSqlite())
  phone.items.clear()
  vi.resetModules() // a fresh order queue per test
  session = await import('./offlineSession.js')
  qa = await import('./offlineQa.js')
})

describe.skipIf(!sqlite)('the QA Center on the phone (Step 7)', () => {
  it('keeps a project’s QA data and reads it back, with when it was kept; only that user’s', async () => {
    const keptAt = await qa.cacheProjectQa('u-2', 'p-web', qaData())
    const saved = await qa.readProjectQa('u-2', 'p-web')
    expect(saved.testCases.map((c) => c.id)).toEqual(['tc-1', 'tc-2'])
    expect(saved.results.map((r) => r.id)).toEqual(['r-1'])
    expect(saved.tasks.map((t) => t.id)).toEqual(['t-1', 't-8'])
    expect(saved).toMatchObject({ operations: [], cachedAt: keptAt })
    expect((await qa.readProjectQa('u-6', 'p-web')).testCases).toEqual([])
    expect((await qa.readProjectQa('u-2', 'p-api')).cachedAt).toBeNull()
  })

  it('a refresh replaces the project’s copy, but keeps what has changes waiting, and never older data', async () => {
    await qa.cacheProjectQa('u-2', 'p-web', qaData())
    await qa.saveTestResult('u-2', 'tc-2', { status: 'passed', notes: '', links: [] })
    const since = new Date().toISOString()
    // The server no longer has tc-2 (deleted meanwhile) and t-1; tc-1 comes back older.
    await new Promise((resolve) => setTimeout(resolve, 5))
    await qa.cacheProjectQa('u-2', 'p-web', qaData({
      testCases: [testCase('tc-1', { updatedAt: '2026-11-01T00:00:00.000Z', title: 'Old' })], tasks: [task('t-8', { type: 'bug' })],
    }), { since })
    const saved = await qa.readProjectQa('u-2', 'p-web')
    // tc-1 keeps its newer copy; tc-2 stays while a result of it waits; t-1 went.
    expect(saved.testCases.map((c) => [c.id, c.title]).sort()).toEqual([['tc-1', 'Case tc-1'], ['tc-2', 'Case tc-2']])
    expect(saved.tasks.map((t) => t.id)).toEqual(['t-8'])
    expect(saved.operations).toHaveLength(1) // the result recorded offline is still there
  })

  it('saves a failure and its bug report together, the report first, linked by its local id', async () => {
    await qa.cacheProjectQa('u-2', 'p-web', qaData())
    const { bug, result: saved } = await qa.saveTestResult('u-2', 'tc-1', failed)
    expect(bug).toMatchObject({ entity: 'bug', operation: 'create', entityId: expect.stringMatching(/^local-/) })
    expect(saved).toMatchObject({ entity: 'test_result', operation: 'create', entityId: expect.stringMatching(/^local-/) })
    expect(saved.payload.input.handoff).toEqual({ type: 'link', taskId: bug.entityId, reopen: false })
    expect(bug.payload.source).toEqual({ testCaseId: 'tc-1', testResultId: saved.entityId })
    expect(saved.payload.base).toMatchObject({ previousResultId: 'r-1', previousStatus: 'passed' })

    // A second run of the same case comes after the first, which it was recorded after.
    const second = await qa.saveTestResult('u-2', 'tc-1', { status: 'passed', notes: '', links: [] })
    expect(second.bug).toBeNull()
    expect(second.result.payload.base).toMatchObject({ previousResultId: saved.entityId, previousStatus: 'failed' })

    // After a restart, all three are still there, in order; the server's copy is untouched.
    vi.resetModules()
    const restarted = await import('./offlineQa.js')
    const kept = await restarted.pendingQaOperations('u-2')
    expect(kept.map((op) => op.entityId)).toEqual([bug.entityId, saved.entityId, second.result.entityId])
    expect((await restarted.readProjectQa('u-2', 'p-web')).results.map((r) => r.id)).toEqual(['r-1'])
  })

  it('refuses a test case that isn’t on the phone, saving nothing', async () => {
    await expect(qa.saveTestResult('u-2', 'tc-404', failed)).rejects.toMatchObject({ code: 'not_found' })
    expect(await count('pending_operations')).toBe(0)
  })

  it('after an online check, forgets QA data of projects whose QA Center the person no longer sees', async () => {
    await qa.cacheProjectQa('u-2', 'p-web', qaData())
    await session.afterOnlineCheck({
      verifiedAt: Date.now(), session: { user: { id: 'u-2' } }, users: [], projects: [{ id: 'p-web' }],
      permissionsByProject: { 'p-web': ['projects.view', 'tasks.view'] }, workspaceName: 'Acme',
    })
    const saved = await qa.readProjectQa('u-2', 'p-web')
    expect([saved.testCases.length, saved.results.length, saved.cachedAt]).toEqual([0, 0, null])
    expect(saved.tasks).toHaveLength(2) // the project's tasks stay (its board is still seen)
  })

  it('signing out deletes the QA data and the results recorded offline; nothing is saved afterwards', async () => {
    await qa.cacheProjectQa('u-2', 'p-web', qaData())
    await qa.saveTestResult('u-2', 'tc-1', failed)
    await session.afterSignOut()
    expect([await count('test_cases'), await count('test_results'), await count('pending_operations')]).toEqual([0, 0, 0])
    await expect(qa.saveTestResult('u-2', 'tc-1', failed)).rejects.toMatchObject({ code: 'signed_out' })
  })

  it('another person signing in removes the previous person’s QA data; a stale save is refused', async () => {
    let signedIn = 'u-2'
    const isCurrent = () => signedIn === 'u-2'
    await qa.cacheProjectQa('u-2', 'p-web', qaData(), {}, isCurrent)
    signedIn = 'u-6'
    await expect(qa.saveTestResult('u-2', 'tc-1', failed, isCurrent)).rejects.toMatchObject({ code: 'signed_out' })
    await session.afterSignIn('u-6')
    expect([await count('test_cases'), await count('test_results')]).toEqual([0, 0])
  })
})
