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

const task = (id, extra = {}) => ({
  id, key: `WEB-${id.slice(2)}`, projectId: 'p-web', type: 'task', status: 'todo', priority: 'medium', title: `Task ${id}`,
  description: '', assigneeId: 'u-1', dueDate: null, storyPoints: null, version: 3,
  updatedAt: '2026-11-10T08:00:00.000Z', ...extra,
})
const input = { title: 'Offline draft', description: '', type: 'task', status: 'todo', priority: 'low', assigneeId: 'u-1',
  dueDate: null, storyPoints: null }

let tasks
let session
beforeEach(async () => {
  phone.db = createLocalDatabase(() => openNodeSqlite())
  phone.items.clear()
  vi.resetModules() // a fresh order queue per test
  session = await import('./offlineSession.js')
  tasks = await import('./offlineTasks.js')
})

describe.skipIf(!sqlite)('My Tasks on the phone (Step 5)', () => {
  it('keeps the list online and reads it back offline, with when it was kept', async () => {
    const cachedAt = await tasks.cacheAssignedTasks('u-1', [task('t-1'), task('t-2')])
    const saved = await tasks.readAssignedTasks('u-1')
    expect(saved.tasks.map((t) => t.id)).toEqual(['t-1', 't-2'])
    expect(saved).toMatchObject({ operations: [], cachedAt })
    expect((await tasks.readAssignedTasks('u-2')).tasks).toEqual([])
  })

  it('saves drafts and changes in the queue only, never in the server’s copy', async () => {
    await tasks.cacheAssignedTasks('u-1', [task('t-1')])
    const draft = await tasks.saveTaskDraft('u-1', { projectId: 'p-web', input })
    expect(draft).toMatchObject({ entity: 'task', operation: 'create', entityId: expect.stringMatching(/^local-/), baseVersion: null })

    const { operation, server } = await tasks.saveTaskChange('u-1', 't-1', { status: 'in_progress', title: 'Renamed' })
    expect(operation).toMatchObject({ operation: 'update', baseVersion: 3, payload: { changes: { status: 'in_progress', title: 'Renamed' } } })
    expect(server).toEqual(task('t-1'))

    // The server's copy is untouched; the queue holds both, in order, after a restart too.
    vi.resetModules()
    const restarted = await import('./offlineTasks.js')
    const saved = await restarted.readAssignedTasks('u-1')
    expect(saved.tasks).toEqual([task('t-1')])
    expect(saved.operations.map((op) => op.operation)).toEqual(['create', 'update'])
    expect(await restarted.countPendingChanges('u-1')).toBe(2)
  })

  it('merges a draft’s edits into it, and refuses a draft or task that isn’t there', async () => {
    const draft = await tasks.saveTaskDraft('u-1', { projectId: 'p-web', input })
    const { operation } = await tasks.saveTaskChange('u-1', draft.entityId, { status: 'in_progress', title: 'Better' })
    expect(operation).toMatchObject({ id: draft.id, operation: 'create', payload: { input: { title: 'Better', status: 'in_progress' } } })
    await expect(tasks.saveTaskChange('u-1', 'local-gone', { title: 'x' })).rejects.toMatchObject({ code: 'not_found' })
    await expect(tasks.saveTaskChange('u-1', 't-404', { title: 'x' })).rejects.toMatchObject({ code: 'not_found' })
    expect(await tasks.countPendingChanges('u-1')).toBe(1)
  })

  it('removes a change made back to the server’s values', async () => {
    await tasks.cacheAssignedTasks('u-1', [task('t-1')])
    await tasks.saveTaskChange('u-1', 't-1', { priority: 'high' })
    expect((await tasks.saveTaskChange('u-1', 't-1', { priority: 'medium' })).operation).toBeNull()
    expect(await tasks.countPendingChanges('u-1')).toBe(0)
  })

  it('a refresh from the server keeps the unsent change and the task it belongs to', async () => {
    await tasks.cacheAssignedTasks('u-1', [task('t-1')])
    await tasks.saveTaskChange('u-1', 't-1', { title: 'Mine' })
    // The server no longer lists it for u-1 (reassigned meanwhile): kept while the change waits.
    await tasks.cacheAssignedTasks('u-1', [task('t-2')])
    const saved = await tasks.readAssignedTasks('u-1')
    expect(saved.tasks.map((t) => t.id).sort()).toEqual(['t-1', 't-2'])
    expect(saved.operations[0].payload.changes).toEqual({ title: 'Mine' })
  })

  it('signing out deletes everything, and nothing is read or saved afterwards', async () => {
    await tasks.cacheAssignedTasks('u-1', [task('t-1')])
    await tasks.saveTaskDraft('u-1', { projectId: 'p-web', input })
    await session.afterSignOut()
    expect(await phone.db.query('SELECT COUNT(*) AS n FROM pending_operations')).toEqual([{ n: 0 }])
    await expect(tasks.saveTaskDraft('u-1', { projectId: 'p-web', input })).rejects.toMatchObject({ code: 'signed_out' })
    await expect(tasks.readAssignedTasks('u-1')).rejects.toMatchObject({ code: 'signed_out' })
    expect(await phone.db.query('SELECT COUNT(*) AS n FROM tasks')).toEqual([{ n: 0 }])
  })

  it('a save started for someone who is no longer signed in is refused', async () => {
    let signedIn = 'u-1'
    const isCurrent = () => signedIn === 'u-1'
    await tasks.cacheAssignedTasks('u-1', [task('t-1')], isCurrent)
    signedIn = 'u-6'
    await expect(tasks.cacheAssignedTasks('u-1', [task('t-2')], isCurrent)).rejects.toMatchObject({ code: 'signed_out' })
    await expect(tasks.saveTaskChange('u-1', 't-1', { title: 'x' }, isCurrent)).rejects.toMatchObject({ code: 'signed_out' })
  })

  it('another person signing in removes the previous person’s tasks and unsent changes', async () => {
    await tasks.cacheAssignedTasks('u-1', [task('t-1')])
    await tasks.saveTaskChange('u-1', 't-1', { title: 'Mine' })
    await session.afterSignIn('u-6')
    expect(await phone.db.query('SELECT COUNT(*) AS n FROM pending_operations')).toEqual([{ n: 0 }])
    expect(await phone.db.query('SELECT COUNT(*) AS n FROM tasks')).toEqual([{ n: 0 }])
  })

  it('the server ending the sign-in keeps the unsent changes for when that person signs in again', async () => {
    await tasks.cacheAssignedTasks('u-1', [task('t-1')])
    await tasks.saveTaskChange('u-1', 't-1', { title: 'Mine' })
    await session.afterSessionEnded()
    await expect(tasks.readAssignedTasks('u-1')).rejects.toMatchObject({ code: 'signed_out' })
    await session.afterSignIn('u-1')
    expect((await tasks.readAssignedTasks('u-1')).operations).toHaveLength(1)
  })
})
