import { describe, expect, it } from 'vitest'
import { createLocalDatabase } from './database.js'
import {
  MEETING_SNAPSHOT_MAX_BYTES,
  MEETING_SNAPSHOT_RESOURCES,
  MEETING_SNAPSHOTS_PER_PROJECT,
  clearAllLocalData,
  createLocalRepository,
} from './localRepository.js'
import { MIGRATIONS } from './migrations.js'
import { nodeSqliteAvailable, openNodeSqlite } from './nodeSqliteDriver.js'

const sqlite = await nodeSqliteAvailable()

// API objects as the server sends them (TaskResponse, BugSummary, TestCaseResponse...).
const task = (id, projectId = 'p-web', extra = {}) => ({
  id, key: `WEB-${id.slice(2)}`, projectId, type: 'task', status: 'todo', priority: 'medium',
  assigneeId: 'u-1', version: 0, updatedAt: '2026-11-09T07:12:00.000Z', title: `Task ${id}`, ...extra,
})
const project = (id) => ({ id, key: id.slice(2).toUpperCase(), name: `Project ${id}` })

function setUp() {
  const db = createLocalDatabase(() => openNodeSqlite())
  const as = (userId, workspace = 'https://devflow.acme.com') =>
    createLocalRepository(db, { workspace, userId }, { now: () => '2026-11-09T08:00:00.000Z' })
  return { db, as }
}

describe.skipIf(!sqlite)('local repository: records', () => {
  it('stores records as the API returned them, and reads, updates and deletes them', async () => {
    const { as } = setUp()
    const alex = as('u-1')
    expect(await alex.put('tasks', [task('t-1'), task('t-2', 'p-pay')])).toBe(2)

    expect(await alex.get('tasks', 't-1')).toEqual(task('t-1'))
    expect((await alex.list('tasks')).map((t) => t.id)).toEqual(['t-1', 't-2'])
    expect((await alex.list('tasks', { projectId: 'p-pay' })).map((t) => t.id)).toEqual(['t-2'])

    await alex.put('tasks', [task('t-1', 'p-web', { status: 'in_review', version: 1 })])
    expect(await alex.get('tasks', 't-1')).toMatchObject({ status: 'in_review', version: 1 })
    expect(await alex.list('tasks')).toHaveLength(2)

    expect(await alex.remove('tasks', 't-1')).toBe(true)
    expect(await alex.remove('tasks', 't-1')).toBe(false)
    expect(await alex.get('tasks', 't-1')).toBeNull()
  })

  it('keeps the columns queries use in step with the payload', async () => {
    const { db, as } = setUp()
    await as('u-1').put('tasks', [task('t-1', 'p-web', { status: 'qa', assigneeId: null, version: 3 })])
    expect(await db.query('SELECT project_id, task_key, type, status, assignee_id, version, server_updated_at, cached_at FROM tasks'))
      .toEqual([{
        project_id: 'p-web', task_key: 'WEB-1', type: 'task', status: 'qa', assignee_id: null, version: 3,
        server_updated_at: '2026-11-09T07:12:00.000Z', cached_at: '2026-11-09T08:00:00.000Z',
      }])
  })

  it('writes a batch all or nothing', async () => {
    const { as } = setUp()
    const alex = as('u-1')
    await expect(alex.put('tasks', [task('t-1'), { id: 't-2', key: 'WEB-2' }])).rejects.toMatchObject({ code: 'invalid_record' })
    await expect(alex.put('tasks', [task('t-1'), task('t-2', 'p-web', { type: null })])).rejects.toMatchObject({ code: 'query_failed' })
    expect(await alex.list('tasks')).toEqual([])
  })

  it('stores each kind of cached data', async () => {
    const { as } = setUp()
    const alex = as('u-1')
    await alex.put('projects', [project('p-web')])
    await alex.put('bugs', [{ id: 't-145', key: 'WEB-145', projectId: 'p-web', status: 'open', severity: 'critical', assigneeId: 'u-1' }])
    await alex.put('test_cases', [{ id: 'tc-1', key: 'TC-1', projectId: 'p-web', title: 'Pay', steps: [{ action: 'Open', expected: 'Opens' }] }])
    await alex.put('test_results', [{ id: 'r-1', testCaseId: 'tc-1', projectId: 'p-web', status: 'failed', executedAt: '2026-11-09T07:00:00.000Z' }])
    expect(await alex.get('projects', 'p-web')).toEqual(project('p-web'))
    expect((await alex.get('bugs', 't-145')).severity).toBe('critical')
    expect((await alex.get('test_cases', 'tc-1')).steps).toHaveLength(1)
    expect(await alex.list('test_results', { projectId: 'p-web' })).toHaveLength(1)
  })

  it('refuses unknown data, records without IDs and a missing user', async () => {
    const { db, as } = setUp()
    const alex = as('u-1')
    await expect(alex.list('users')).rejects.toMatchObject({ code: 'unknown_table' })
    await expect(alex.get('tasks; DROP TABLE tasks', 't-1')).rejects.toMatchObject({ code: 'unknown_table' })
    await expect(alex.list('toString')).rejects.toMatchObject({ code: 'unknown_table' })
    await expect(alex.list('projects', { projectId: 'p-web' })).rejects.toMatchObject({ code: 'invalid_filter' })
    await expect(alex.put('tasks', [{ ...task('t-1'), id: '' }])).rejects.toMatchObject({ code: 'invalid_record' })
    expect(() => createLocalRepository(db, { workspace: 'https://devflow.acme.com', userId: '' })).toThrow(/signed-in user/)
    expect(() => createLocalRepository(db, { userId: 'u-1' })).toThrow(/workspace/)
  })

  it('treats hostile values as plain values', async () => {
    const { as } = setUp()
    const alex = as('u-1')
    const id = "t-9' OR '1'='1"
    await alex.put('tasks', [task('t-1'), task(id)])
    expect((await alex.get('tasks', id)).id).toBe(id)
    expect(await alex.list('tasks', { projectId: "p-web' OR '1'='1" })).toEqual([])
    expect(await alex.remove('tasks', "x' OR '1'='1")).toBe(false)
    expect(await alex.list('tasks')).toHaveLength(2)
  })
})

describe.skipIf(!sqlite)('local repository: one user, one server', () => {
  it('never shows one person\'s data to another, or one server\'s to another', async () => {
    const { as } = setUp()
    const alex = as('u-1')
    const sofia = as('u-4')
    const alexElsewhere = as('u-1', 'https://other.example.com')
    await alex.put('tasks', [task('t-1')])
    await sofia.put('tasks', [task('t-1', 'p-web', { title: 'Sofia sees it differently' })])

    expect((await alex.get('tasks', 't-1')).title).toBe('Task t-1')
    expect((await sofia.get('tasks', 't-1')).title).toBe('Sofia sees it differently')
    expect(await alexElsewhere.get('tasks', 't-1')).toBeNull()
    expect(await alexElsewhere.list('tasks')).toEqual([])

    expect(await sofia.remove('tasks', 't-1')).toBe(true)
    expect(await alex.get('tasks', 't-1')).not.toBeNull()
  })

  it('forgets projects the person no longer sees, and everything on clear()', async () => {
    const { db, as } = setUp()
    const alex = as('u-1')
    const sofia = as('u-4')
    await alex.put('projects', [project('p-web'), project('p-pay')])
    await alex.put('tasks', [task('t-1'), task('t-2', 'p-pay')])
    await alex.put('test_results', [{ id: 'r-1', testCaseId: 'tc-1', projectId: 'p-pay', status: 'passed' }])
    await alex.setSyncState('tasks', { cursor: '42' }, 'p-pay')
    await alex.setSyncState('tasks', { cursor: '41' }, 'p-web')
    await sofia.put('tasks', [task('t-2', 'p-pay')])

    await alex.keepOnlyProjects(['p-web'])
    expect((await alex.list('projects')).map((p) => p.id)).toEqual(['p-web'])
    expect((await alex.list('tasks')).map((t) => t.id)).toEqual(['t-1'])
    expect(await alex.list('test_results')).toEqual([])
    expect(await alex.getSyncState('tasks', 'p-pay')).toBeNull()
    expect(await alex.getSyncState('tasks', 'p-web')).toMatchObject({ cursor: '41' })
    expect(await sofia.list('tasks')).toHaveLength(1) // someone else's data untouched

    await db.run("INSERT INTO pending_operations (id, workspace, user_id, entity, entity_id, operation, payload, created_at, updated_at) VALUES ('op-1', 'https://devflow.acme.com', 'u-1', 'task', 't-1', 'update', '{}', 'now', 'now')")
    expect(await alex.clear()).toBeGreaterThan(0)
    for (const name of ['projects', 'tasks', 'bugs', 'test_cases', 'test_results']) expect(await alex.list(name)).toEqual([])
    expect(await alex.getSyncState('tasks', 'p-web')).toBeNull()
    expect(await db.query('SELECT COUNT(*) AS n FROM pending_operations')).toEqual([{ n: 0 }])
    expect(await sofia.list('tasks')).toHaveLength(1)
  })

  it('forgets everyone else’s data on the phone, keeping this user’s', async () => {
    const { db, as } = setUp()
    await as('u-1').put('tasks', [task('t-1')])
    await as('u-4').put('tasks', [task('t-1')])
    await as('u-1', 'https://other.example.com').put('tasks', [task('t-1')])
    await as('u-4').setSyncState('tasks', { cursor: '9' })
    expect(await as('u-1').forgetOtherUsers()).toBe(3)
    expect(await db.query('SELECT workspace, user_id FROM tasks')).toEqual([{ workspace: 'https://devflow.acme.com', user_id: 'u-1' }])
    expect(await db.query('SELECT COUNT(*) AS n FROM sync_state')).toEqual([{ n: 0 }])
  })

  it('clears everyone’s data on the phone when signing out, keeping the schema', async () => {
    const { db, as } = setUp()
    await as('u-1').put('tasks', [task('t-1')])
    await as('u-1').put('projects', [project('p-web')])
    await as('u-4', 'https://other.example.com').put('tasks', [task('t-2')])
    await as('u-1').setSyncState('tasks', { cursor: '3' })
    await db.run("INSERT INTO pending_operations (id, workspace, user_id, entity, entity_id, operation, payload, created_at, updated_at) VALUES ('op-1', 'https://devflow.acme.com', 'u-1', 'task', 't-1', 'update', '{}', 'now', 'now')")
    expect(await clearAllLocalData(db)).toBe(5) // 2 tasks, 1 project, 1 sync state, 1 pending change
    for (const name of ['projects', 'tasks', 'bugs', 'test_cases', 'test_results', 'sync_state', 'pending_operations']) {
      expect(await db.query(`SELECT COUNT(*) AS n FROM ${name}`)).toEqual([{ n: 0 }])
    }
    expect(await db.schemaVersion()).toBe(MIGRATIONS.length)
    expect(await as('u-1').put('tasks', [task('t-1')])).toBe(1) // still usable
  })

  it('updates a cached record in place', async () => {
    const { db, as } = setUp()
    const alex = as('u-1')
    await alex.put('tasks', [task('t-1')])
    const [{ rowid }] = await db.query('SELECT rowid FROM tasks')
    await alex.put('tasks', [task('t-1', 'p-web', { status: 'qa' })])
    expect(await db.query('SELECT rowid, status FROM tasks')).toEqual([{ rowid, status: 'qa' }])
  })

  it('records when data was last brought up to date', async () => {
    const { as } = setUp()
    const alex = as('u-1')
    expect(await alex.getSyncState('tasks')).toBeNull()
    await alex.setSyncState('tasks', { cursor: 'c-1', syncedAt: '2026-11-09T09:00:00.000Z' })
    expect(await alex.getSyncState('tasks')).toEqual({ cursor: 'c-1', syncedAt: '2026-11-09T09:00:00.000Z' })
    expect(await as('u-4').getSyncState('tasks')).toBeNull()
  })
})

describe.skipIf(!sqlite)('local repository: My Tasks and the pending-operations queue (Step 5)', () => {
  // A clock that moves on: each write gets its own time, as on a phone.
  function setUpTimed() {
    const db = createLocalDatabase(() => openNodeSqlite())
    let tick = 0
    const now = () => new Date(Date.UTC(2026, 10, 11, 9, 0, tick++)).toISOString()
    const ids = ['op-a', 'op-b', 'op-c', 'op-d']
    const as = (userId, workspace = 'https://devflow.acme.com') => createLocalRepository(db, { workspace, userId }, { now })
    return { db, as, newId: () => ids.shift() }
  }
  const update = (changes) => () => ({ operation: 'update', payload: { changes }, baseVersion: 4 })

  it('filters on the assignee, and refuses filters it doesn’t know', async () => {
    const { as } = setUp()
    const alex = as('u-1')
    await alex.put('tasks', [task('t-1'), task('t-2', 'p-web', { assigneeId: 'u-2' })])
    expect((await alex.list('tasks', { assigneeId: 'u-1' })).map((t) => t.id)).toEqual(['t-1'])
    expect((await alex.list('tasks', { projectId: 'p-web', assigneeId: 'u-2' })).map((t) => t.id)).toEqual(['t-2'])
    await expect(alex.list('tasks', { title: 'x' })).rejects.toMatchObject({ code: 'invalid_filter' })
    await expect(alex.list('projects', { assigneeId: 'u-1' })).rejects.toMatchObject({ code: 'invalid_filter' })
  })

  it('replaces My Tasks with the server’s list, keeping tasks with unsent changes', async () => {
    const { db, as, newId } = setUpTimed()
    const alex = as('u-1')
    await alex.replaceAssignedTasks([task('t-1'), task('t-2'), task('t-3')])
    await alex.changePendingOperation('task', 't-3', update({ title: 'Mine' }), { newId })
    // Someone else's task in the same table (not part of My Tasks) is left alone.
    await alex.put('tasks', [task('t-9', 'p-web', { assigneeId: 'u-2' })])

    const syncedAt = await alex.replaceAssignedTasks([task('t-1', 'p-web', { status: 'qa', version: 5 })])
    expect((await alex.list('tasks')).map((t) => t.id).sort()).toEqual(['t-1', 't-3', 't-9'])
    expect(await alex.get('tasks', 't-1')).toMatchObject({ status: 'qa', version: 5 })
    expect(await alex.getSyncState('assigned_tasks')).toEqual({ cursor: null, syncedAt })
    expect(await db.query('SELECT COUNT(*) AS n FROM pending_operations')).toEqual([{ n: 1 }])

    // An empty list (nothing assigned any more) is a complete answer too.
    await alex.replaceAssignedTasks([])
    expect((await alex.list('tasks')).map((t) => t.id).sort()).toEqual(['t-3', 't-9'])
  })

  it('writes nothing of a list it can’t keep whole', async () => {
    const { as } = setUpTimed()
    const alex = as('u-1')
    await alex.replaceAssignedTasks([task('t-1')])
    await expect(alex.replaceAssignedTasks([task('t-2'), { id: 't-3' }])).rejects.toMatchObject({ code: 'invalid_record' })
    expect((await alex.list('tasks')).map((t) => t.id)).toEqual(['t-1'])
  })

  it('keeps one operation per entity: merged in place, same id and place in the queue', async () => {
    const { as, newId } = setUpTimed()
    const alex = as('u-1')
    const first = await alex.changePendingOperation('task', 't-1', update({ title: 'A' }), { newId })
    await alex.changePendingOperation('task', 't-2', update({ title: 'B' }), { newId })
    const merged = await alex.changePendingOperation(
      'task',
      't-1',
      (existing) => ({ ...existing, payload: { changes: { ...existing.payload.changes, status: 'in_progress' } } }),
      { newId },
    )
    expect(merged).toMatchObject({ id: 'op-a', createdAt: first.createdAt, baseVersion: 4 })
    expect(merged.updatedAt > first.updatedAt).toBe(true)

    // A restart: a new repository on the same database reads the queue back, in order.
    const again = as('u-1')
    const queue = await again.pendingOperations({ entity: 'task' })
    expect(queue.map((op) => [op.id, op.entityId, op.payload.changes])).toEqual([
      ['op-a', 't-1', { title: 'A', status: 'in_progress' }],
      ['op-b', 't-2', { title: 'B' }],
    ])
    expect(queue[0]).toMatchObject({ entity: 'task', operation: 'update', status: 'pending', attempts: 0, lastError: null })
    expect(await again.pendingOperations({ entity: 'bug' })).toEqual([])
  })

  it('removes the operation when nothing is left to send', async () => {
    const { as, newId } = setUpTimed()
    const alex = as('u-1')
    await alex.changePendingOperation('task', 't-1', update({ title: 'A' }), { newId })
    expect(await alex.changePendingOperation('task', 't-1', () => null)).toBeNull()
    expect(await alex.pendingOperations()).toEqual([])
    expect(await alex.changePendingOperation('task', 't-2', () => null)).toBeNull()
  })

  it('changes nothing when deciding fails, and never an operation being sent', async () => {
    const { db, as, newId } = setUpTimed()
    const alex = as('u-1')
    await alex.changePendingOperation('task', 't-1', update({ title: 'A' }), { newId })
    await expect(
      alex.changePendingOperation('task', 't-1', () => {
        throw new Error('refused')
      }),
    ).rejects.toThrow('refused')
    await expect(alex.changePendingOperation('task', 't-1', () => ({ operation: '', payload: {} }))).rejects.toMatchObject({
      code: 'invalid_record',
    })
    expect((await alex.pendingOperations()).map((op) => op.payload.changes)).toEqual([{ title: 'A' }])

    await db.run("UPDATE pending_operations SET status = 'syncing'")
    await expect(alex.changePendingOperation('task', 't-1', update({ title: 'B' }))).rejects.toMatchObject({
      code: 'operation_sending',
    })
  })

  it('never merges into or removes an operation that sending has started on', async () => {
    const { db, as, newId } = setUpTimed()
    const alex = as('u-1')
    await alex.changePendingOperation('task', 't-1', update({ title: 'A' }), { newId })
    await db.run("UPDATE pending_operations SET status = 'failed_retryable', attempts = 1")
    await expect(alex.changePendingOperation('task', 't-1', update({ title: 'B' }))).rejects.toMatchObject({
      code: 'operation_sending',
    })
    await expect(alex.changePendingOperation('task', 't-1', () => null)).rejects.toMatchObject({ code: 'operation_sending' })
    await db.run("UPDATE pending_operations SET status = 'pending', attempts = 2")
    await expect(alex.changePendingOperation('task', 't-1', () => null)).rejects.toMatchObject({ code: 'operation_sending' })
    expect(await alex.pendingOperations()).toHaveLength(1)
  })

  it('keeps the queue in the order changes were made, even with the phone’s clock set back', async () => {
    const times = ['2026-11-11T10:00:00.000Z', '2026-11-11T09:00:00.000Z', '2026-11-11T08:00:00.000Z']
    const ids = ['op-1', 'op-2', 'op-3']
    const db = createLocalDatabase(() => openNodeSqlite())
    const alex = createLocalRepository(db, { workspace: 'https://devflow.acme.com', userId: 'u-1' }, { now: () => times.shift() ?? 'x' })
    for (const id of ['t-1', 't-2', 't-3']) await alex.changePendingOperation('task', id, update({ title: id }), { newId: () => ids.shift() })
    expect((await alex.pendingOperations()).map((op) => op.id)).toEqual(['op-1', 'op-2', 'op-3'])
  })

  it('keeps a task with an unsent change when its project is no longer visible', async () => {
    const { as, newId } = setUpTimed()
    const alex = as('u-1')
    await alex.put('tasks', [task('t-1', 'p-pay'), task('t-2', 'p-pay')])
    await alex.changePendingOperation('task', 't-1', update({ title: 'Mine' }), { newId })
    await alex.keepOnlyProjects(['p-web'])
    expect((await alex.list('tasks')).map((t) => t.id)).toEqual(['t-1'])
    expect(await alex.pendingOperations()).toHaveLength(1)
  })

  it('keeps each person’s queue to themselves, and clears it with their data', async () => {
    const { as, newId } = setUpTimed()
    await as('u-1').changePendingOperation('task', 't-1', update({ title: 'A' }), { newId })
    await as('u-2').changePendingOperation('task', 't-1', update({ title: 'B' }), { newId })
    await as('u-1', 'https://other.example.com').changePendingOperation('task', 't-1', update({ title: 'C' }), { newId })
    expect((await as('u-1').pendingOperations()).map((op) => op.payload.changes.title)).toEqual(['A'])
    expect((await as('u-2').pendingOperations()).map((op) => op.payload.changes.title)).toEqual(['B'])

    await as('u-2').forgetOtherUsers()
    expect(await as('u-1').pendingOperations()).toEqual([])
    expect(await as('u-2').pendingOperations()).toHaveLength(1)
    await as('u-2').clear()
    expect(await as('u-2').pendingOperations()).toEqual([])
  })
})

describe.skipIf(!sqlite)('local repository: sending the queue (Step 8)', () => {
  function setUpQueue() {
    const { db, as } = setUp()
    const alex = as('u-1')
    let n = 0
    const newId = () => `op-${++n}`
    const draft = (id, extra = {}) =>
      alex.changePendingOperation('task', id, () => ({ operation: 'create', payload: { projectId: 'p-web', input: { title: id }, ...extra } }), { newId })
    return { db, as, alex, draft }
  }

  it('notes each operation’s project: the payload’s, or the kept record’s for an update', async () => {
    const { alex, draft } = setUpQueue()
    await alex.put('tasks', [task('t-1', 'p-pay')])
    await draft('local-a')
    await alex.changePendingOperation('task', 't-1', () => ({ operation: 'update', payload: { changes: { title: 'B' } }, baseVersion: 0 }), { newId: () => 'op-9' })
    expect((await alex.pendingOperations()).map((op) => [op.entityId, op.projectId])).toEqual([['local-a', 'p-web'], ['t-1', 'p-pay']])
  })

  it('keeps an answer, the draft’s server id and the swapped references in one transaction, then deletes the operation', async () => {
    const { alex, draft } = setUpQueue()
    await draft('local-t1')
    await alex.changePendingOperation('bug', 'local-b1', () => ({ operation: 'create', payload: { projectId: 'p-web', input: { relatedTaskId: 'local-t1' } } }), { newId: () => 'op-b' })
    await alex.recordStep('op-1', {
      progress: { done: 1 },
      records: [{ name: 'tasks', record: task('t-101') }],
      done: true,
      mapping: { localId: 'local-t1', entity: 'task', serverId: 't-101', serverKey: 'WEB-101' },
      rewrite: (op) => ({ ...op.payload, input: { relatedTaskId: 't-101' } }),
    })
    expect((await alex.pendingOperations()).map((op) => [op.id, op.payload.input.relatedTaskId])).toEqual([['op-b', 't-101']])
    expect(await alex.serverIdOf('local-t1')).toEqual({ entity: 'task', serverId: 't-101', serverKey: 'WEB-101' })
    expect(await alex.get('tasks', 't-101')).toMatchObject({ key: 'WEB-101' })
  })

  it('keeps nothing of an answer when part of it can’t be written (all or none)', async () => {
    const { alex, draft } = setUpQueue()
    await draft('local-t1')
    await expect(alex.recordStep('op-1', {
      progress: { done: 1 },
      records: [{ name: 'tasks', record: task('t-101') }, { name: 'tasks', record: { id: 't-102' } }], // no project
      done: true,
      mapping: { localId: 'local-t1', entity: 'task', serverId: 't-101' },
    })).rejects.toMatchObject({ code: 'invalid_record' })
    expect(await alex.pendingOperations()).toHaveLength(1)
    expect(await alex.serverIdOf('local-t1')).toBeNull()
    expect(await alex.get('tasks', 't-101')).toBeNull()
  })

  it('never lets a late answer replace a newer record kept on the phone', async () => {
    const { alex, draft } = setUpQueue()
    await alex.put('tasks', [task('t-1', 'p-web', { title: 'Newer', updatedAt: '2026-11-10T00:00:00.000Z' })])
    await draft('local-a')
    await alex.recordStep('op-1', { progress: {}, records: [{ name: 'tasks', record: task('t-1', 'p-web', { title: 'Older' }) }] })
    expect((await alex.get('tasks', 't-1')).title).toBe('Newer')
  })

  it('puts operations left syncing back to pending, and records sync states', async () => {
    const { alex, draft } = setUpQueue()
    await draft('local-a')
    await alex.updateSync('op-1', { status: 'syncing', progress: { steps: [{ key: 'op-1' }], done: 0 } })
    await expect(alex.changePendingOperation('task', 'local-a', () => ({ operation: 'create', payload: { projectId: 'p-web', input: {} } })))
      .rejects.toMatchObject({ code: 'operation_sending' }) // never changed once sending started
    expect(await alex.resetInterrupted()).toBe(1)
    expect(await alex.pendingOperation('op-1')).toMatchObject({ status: 'pending', progress: { steps: [{ key: 'op-1' }] } })
  })

  it('discards into a copy kept for the person, and forgets copies older than 30 days', async () => {
    const { alex, as, draft } = setUpQueue()
    await draft('local-a')
    expect(await alex.discardOperation('op-1', 'kept_server_version')).toMatchObject({ entityId: 'local-a' })
    expect(await alex.pendingOperations()).toEqual([])
    expect(await alex.discardedOperations()).toMatchObject([{ id: 'op-1', reason: 'kept_server_version', payload: { input: { title: 'local-a' } } }])
    expect(await as('u-2').discardedOperations()).toEqual([])
    expect(await alex.pruneDiscarded('2026-11-01T00:00:00.000Z')).toBe(0)
    expect(await alex.pruneDiscarded('2026-12-31T00:00:00.000Z')).toBe(1)
  })

  it('resolves a conflict into the new change, keeping the old one as a copy', async () => {
    const { alex } = setUpQueue()
    await alex.changePendingOperation('task', 't-1', () => ({ operation: 'update', payload: { changes: { title: 'Mine', priority: 'high' } }, baseVersion: 3 }), { newId: () => 'op-1' })
    await alex.updateSync('op-1', { status: 'conflict', attempts: 1, conflict: { title: 'Theirs', version: 4 } })
    await alex.resolveOperation('op-1', { payload: { changes: { priority: 'high' }, original: { priority: 'low' } }, baseVersion: 4, progress: { round: 1 } })
    expect(await alex.pendingOperation('op-1')).toMatchObject({
      status: 'pending', attempts: 0, conflict: null, baseVersion: 4, payload: { changes: { priority: 'high' } }, progress: { round: 1 },
    })
    expect((await alex.discardedOperations())[0]).toMatchObject({ id: 'op-1:r1', reason: 'conflict_resolution', payload: { changes: { title: 'Mine' } } })
  })

  it('counts the unsent changes of other people and servers that signing in would delete', async () => {
    const { as, draft } = setUpQueue()
    await draft('local-a')
    expect(await as('u-1').othersPendingCount()).toBe(0)
    expect(await as('u-2').othersPendingCount()).toBe(1)
    expect(await as('u-1', 'https://other.example.com').othersPendingCount()).toBe(1)
  })
})

describe.skipIf(!sqlite)('local repository: Meetings snapshots, read-only (Step 1A)', () => {
  /** A repository whose clock moves on a second each time it's read, so each snapshot is newer. */
  function ticking(db, userId = 'u-1', workspace = 'https://devflow.acme.com') {
    let second = 0
    const now = () => new Date(Date.UTC(2026, 11, 10, 8, 0, second++)).toISOString()
    return createLocalRepository(db, { workspace, userId }, { now })
  }
  const meetings = [{ id: 'mtg-web-review', title: 'Sprint review prep', occurrences: ['2026-12-10T13:00:00Z'] }]

  it('keeps an answer as the server sent it, replaces it, lists and forgets it', async () => {
    const db = createLocalDatabase(() => openNodeSqlite())
    const alex = ticking(db)
    const keptAt = await alex.putMeetingSnapshot('meetings', 'p-web', 'p-web', meetings)
    expect(keptAt).toBe('2026-12-10T08:00:00.000Z')
    expect(await alex.getMeetingSnapshot('meetings', 'p-web')).toEqual({
      projectId: 'p-web',
      payload: meetings,
      cachedAt: '2026-12-10T08:00:00.000Z',
    })

    // The same answer again replaces it: one row, the newer time.
    await alex.putMeetingSnapshot('meetings', 'p-web', 'p-web', [])
    expect(await alex.getMeetingSnapshot('meetings', 'p-web')).toMatchObject({ payload: [], cachedAt: '2026-12-10T08:00:01.000Z' })
    expect(await db.query('SELECT COUNT(*) AS n FROM meeting_snapshots')).toEqual([{ n: 1 }])

    await alex.putMeetingSnapshot('minutes', 'mtg-web-review|2026-12-03', 'p-web', { revision: 1 })
    await alex.putMeetingSnapshot('minutes', 'mtg-pay-sync|2026-11-30', 'p-pay', { revision: 2 })
    expect((await alex.listMeetingSnapshots('minutes')).map((row) => row.scopeKey)).toEqual([
      'mtg-pay-sync|2026-11-30',
      'mtg-web-review|2026-12-03',
    ])
    expect(await alex.listMeetingSnapshots('minutes', { projectId: 'p-web' })).toEqual([
      { scopeKey: 'mtg-web-review|2026-12-03', projectId: 'p-web', payload: { revision: 1 }, cachedAt: '2026-12-10T08:00:02.000Z' },
    ])

    expect(await alex.removeMeetingSnapshot('minutes', 'mtg-web-review|2026-12-03')).toBe(true)
    expect(await alex.removeMeetingSnapshot('minutes', 'mtg-web-review|2026-12-03')).toBe(false)
    expect(await alex.getMeetingSnapshot('minutes', 'mtg-web-review|2026-12-03')).toBeNull()
  })

  it('refuses a snapshot without its scope, project or answer, keeping the one before', async () => {
    const db = createLocalDatabase(() => openNodeSqlite())
    const alex = ticking(db)
    await alex.putMeetingSnapshot('decisions', 'p-web', 'p-web', { items: [] })
    await expect(alex.putMeetingSnapshot('decisions', ' ', 'p-web', {})).rejects.toMatchObject({ code: 'invalid_record' })
    await expect(alex.putMeetingSnapshot('decisions', 'p-web', null, {})).rejects.toMatchObject({ code: 'invalid_record' })
    await expect(alex.putMeetingSnapshot('decisions', 'p-web', 'p-web', undefined)).rejects.toMatchObject({ code: 'invalid_record' })
    expect(await alex.getMeetingSnapshot('decisions', 'p-web')).toMatchObject({ payload: { items: [] } })
  })

  it('accepts only the registered kinds of snapshot, reading or writing', async () => {
    const db = createLocalDatabase(() => openNodeSqlite())
    const alex = ticking(db)
    expect(MEETING_SNAPSHOT_RESOURCES).toContain('decisions')
    expect(Object.isFrozen(MEETING_SNAPSHOT_RESOURCES)).toBe(true)
    await alex.putMeetingSnapshot('decisions', 'p-web', 'p-web', { items: [] })
    for (const name of ['', 'tasks', 'DECISIONS', 'decisions; DROP TABLE tasks', null, undefined, 42]) {
      await expect(alex.putMeetingSnapshot(name, 'p-web', 'p-web', {})).rejects.toMatchObject({ code: 'unknown_resource' })
      await expect(alex.getMeetingSnapshot(name, 'p-web')).rejects.toMatchObject({ code: 'unknown_resource' })
      await expect(alex.listMeetingSnapshots(name)).rejects.toMatchObject({ code: 'unknown_resource' })
      await expect(alex.removeMeetingSnapshot(name, 'p-web')).rejects.toMatchObject({ code: 'unknown_resource' })
    }
    expect(await db.query('SELECT resource FROM meeting_snapshots')).toEqual([{ resource: 'decisions' }])
    // Every registered kind can be kept.
    for (const name of MEETING_SNAPSHOT_RESOURCES) await alex.putMeetingSnapshot(name, 'k', 'p-web', {})
    expect(await db.query('SELECT COUNT(*) AS n FROM meeting_snapshots')).toEqual([{ n: MEETING_SNAPSHOT_RESOURCES.length + 1 }])
  })

  it('measures the size limit in UTF-8 bytes, keeping the one before when refused', async () => {
    const db = createLocalDatabase(() => openNodeSqlite())
    const alex = ticking(db)
    await alex.putMeetingSnapshot('minutes', 'mtg-1|2026-12-03', 'p-web', 'kept')
    // JSON adds 2 bytes of quotes: exactly the limit is accepted, one byte more is not.
    await alex.putMeetingSnapshot('minutes', 'mtg-2|2026-12-03', 'p-web', 'x'.repeat(MEETING_SNAPSHOT_MAX_BYTES - 2))
    await expect(
      alex.putMeetingSnapshot('minutes', 'mtg-1|2026-12-03', 'p-web', 'x'.repeat(MEETING_SNAPSHOT_MAX_BYTES - 1)),
    ).rejects.toMatchObject({ code: 'too_large' })
    // "é" is one character but two bytes: under the limit in characters, over it in bytes.
    const accents = 'é'.repeat(MEETING_SNAPSHOT_MAX_BYTES / 2)
    expect(JSON.stringify(accents).length).toBeLessThan(MEETING_SNAPSHOT_MAX_BYTES)
    await expect(alex.putMeetingSnapshot('minutes', 'mtg-1|2026-12-03', 'p-web', accents)).rejects.toMatchObject({
      code: 'too_large',
    })
    expect(await alex.getMeetingSnapshot('minutes', 'mtg-1|2026-12-03')).toMatchObject({ payload: 'kept' })
  })

  it('keeps each person’s snapshots apart, per server', async () => {
    const db = createLocalDatabase(() => openNodeSqlite())
    await ticking(db, 'u-1').putMeetingSnapshot('meetings', 'p-web', 'p-web', meetings)
    expect(await ticking(db, 'u-2').getMeetingSnapshot('meetings', 'p-web')).toBeNull()
    expect(await ticking(db, 'u-1', 'https://other.example.com').getMeetingSnapshot('meetings', 'p-web')).toBeNull()
    expect(await ticking(db, 'u-2').listMeetingSnapshots('meetings')).toEqual([])
    await ticking(db, 'u-2').putMeetingSnapshot('meetings', 'p-web', 'p-web', [])
    expect((await ticking(db, 'u-1').getMeetingSnapshot('meetings', 'p-web')).payload).toEqual(meetings)
  })

  it('keeps the newest snapshots of a project up to the limit, never the one just kept', async () => {
    const db = createLocalDatabase(() => openNodeSqlite())
    const alex = ticking(db)
    for (let i = 0; i < MEETING_SNAPSHOTS_PER_PROJECT; i++) {
      await alex.putMeetingSnapshot('minutes', `mtg-${i}|2026-12-01`, 'p-web', { i })
    }
    await alex.putMeetingSnapshot('meetings', 'p-pay', 'p-pay', []) // another project: not counted
    await alex.putMeetingSnapshot('minutes', 'mtg-new|2026-12-01', 'p-web', { i: 'new' })

    const web = await alex.listMeetingSnapshots('minutes', { projectId: 'p-web' })
    expect(web).toHaveLength(MEETING_SNAPSHOTS_PER_PROJECT)
    expect(web[0].scopeKey).toBe('mtg-new|2026-12-01')
    expect(web.map((row) => row.scopeKey)).not.toContain('mtg-0|2026-12-01') // the oldest went
    expect(await alex.getMeetingSnapshot('meetings', 'p-pay')).not.toBeNull()
  })

  it('forgets the snapshots of projects whose Meetings the person no longer sees', async () => {
    const db = createLocalDatabase(() => openNodeSqlite())
    const alex = ticking(db)
    await alex.putMeetingSnapshot('meetings', 'p-web', 'p-web', [])
    await alex.putMeetingSnapshot('decisions', 'p-pay', 'p-pay', {})
    await alex.putMeetingSnapshot('minutes', 'mtg-fld|2026-12-01', 'p-fld', {})
    await ticking(db, 'u-2').putMeetingSnapshot('meetings', 'p-pay', 'p-pay', [])

    expect(await alex.keepOnlyMeetingProjects(['p-web', 'p-fld'])).toBe(1)
    expect(await alex.getMeetingSnapshot('decisions', 'p-pay')).toBeNull()
    expect(await alex.getMeetingSnapshot('meetings', 'p-web')).not.toBeNull()
    // Removed from a project altogether: keepOnlyProjects takes its snapshots too.
    await alex.keepOnlyProjects(['p-web'])
    expect(await alex.getMeetingSnapshot('minutes', 'mtg-fld|2026-12-01')).toBeNull()
    // Not the server's list (a failed or missing answer): refused, nothing forgotten.
    await expect(alex.keepOnlyMeetingProjects(undefined)).rejects.toMatchObject({ code: 'invalid_filter' })
    await expect(alex.keepOnlyMeetingProjects(null)).rejects.toMatchObject({ code: 'invalid_filter' })
    expect(await alex.getMeetingSnapshot('meetings', 'p-web')).not.toBeNull()
    // Meetings seen nowhere (the server said so): none left. Someone else's stay.
    expect(await alex.keepOnlyMeetingProjects([])).toBe(1)
    expect(await alex.listMeetingSnapshots('meetings')).toEqual([])
    expect(await ticking(db, 'u-2').getMeetingSnapshot('meetings', 'p-pay')).not.toBeNull()
  })

  it('goes with the rest of the person’s data: clearing, another person signing in, signing out', async () => {
    const db = createLocalDatabase(() => openNodeSqlite())
    await ticking(db, 'u-1').putMeetingSnapshot('meetings', 'p-web', 'p-web', [])
    await ticking(db, 'u-2').putMeetingSnapshot('meetings', 'p-web', 'p-web', [])
    await ticking(db, 'u-3').putMeetingSnapshot('meetings', 'p-web', 'p-web', [])

    expect(await ticking(db, 'u-1').clear()).toBe(1)
    expect(await ticking(db, 'u-2').forgetOtherUsers()).toBe(1) // u-3's
    expect(await ticking(db, 'u-2').getMeetingSnapshot('meetings', 'p-web')).not.toBeNull()
    expect(await clearAllLocalData(db)).toBe(1)
    expect(await db.query('SELECT COUNT(*) AS n FROM meeting_snapshots')).toEqual([{ n: 0 }])
  })
})
