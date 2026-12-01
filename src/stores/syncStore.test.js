import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

// The Android app, with the phone's queue and the runner faked.
vi.mock('@/platform/platform.js', () => ({ isNativeApp: () => true, apiBaseUrl: () => '' }))
const native = vi.hoisted(() => ({ run: vi.fn(), readSyncQueue: vi.fn() }))
vi.mock('@/platform/offlineSync.js', () => ({
  createSyncRunner: () => ({ run: native.run }),
  readSyncQueue: native.readSyncQueue,
}))
const device = vi.hoisted(() => ({ verifyServer: vi.fn() }))
vi.mock('@/platform/deviceSession.js', () => ({ deviceSession: { signInGeneration: () => 1, verifyServer: device.verifyServer } }))

const { useSyncStore } = await import('./syncStore.js')
const { useAuthStore } = await import('./authStore.js')
const { useWorkspaceStore } = await import('./workspaceStore.js')
const { useLiveStore } = await import('./liveStore.js')
const { useToastStore } = await import('./toastStore.js')

const summary = (extra = {}) => ({ sent: 0, conflicts: 0, blocked: 0, failed: 0, stopped: null, ...extra })

function signedIn({ offline = false } = {}) {
  const auth = useAuthStore()
  auth.user = { id: 'u-1' }
  auth.status = 'signed-in'
  auth.mode = offline ? 'offline' : 'online'
  auth.ensureSessionChecked = vi.fn(async () => {})
  const workspace = useWorkspaceStore()
  workspace.status = 'ready'
  workspace.loadedFor = 'u-1'
  workspace.ensureLoaded = vi.fn(async () => {})
  workspace.refreshAccess = vi.fn(async () => {})
  return { auth, workspace }
}

describe('sync store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    native.run.mockReset()
    native.readSyncQueue.mockReset()
    native.readSyncQueue.mockResolvedValue({ operations: [], mappings: [] })
    device.verifyServer.mockReset()
    device.verifyServer.mockResolvedValue(undefined)
  })

  it('another environment’s server (Step 12): nothing is sent, the queue isn’t touched, and it is said even without Sync now', async () => {
    signedIn()
    const mismatch = Object.assign(new Error('This is the DevFlow UAT app, but its server address leads to a DEV server.'), {
      code: 'environment_mismatch',
    })
    device.verifyServer.mockRejectedValue(mismatch)
    const errors = vi.spyOn(useToastStore(), 'error')
    vi.spyOn(console, 'warn').mockImplementation(() => {})
    expect(await useSyncStore().sync()).toBeNull()
    expect(native.run).not.toHaveBeenCalled()
    expect(native.readSyncQueue).not.toHaveBeenCalled()
    expect(errors).toHaveBeenCalledWith(mismatch.message)
  })

  it('doesn’t run offline or signed out', async () => {
    signedIn({ offline: true })
    expect(await useSyncStore().sync({ manual: true })).toBeNull()
    expect(native.run).not.toHaveBeenCalled()
  })

  it('runs one at a time: a second trigger joins the run going on, never a second worker', async () => {
    signedIn()
    let finish
    let concurrent = 0
    let most = 0
    native.run.mockImplementation(() => {
      concurrent += 1
      most = Math.max(most, concurrent)
      return new Promise((resolve) => (finish = (value) => { concurrent -= 1; resolve(value) }))
    })
    const sync = useSyncStore()
    const first = sync.sync()
    const second = sync.sync({ manual: true })
    sync.sync()
    await vi.waitFor(() => expect(native.run).toHaveBeenCalledTimes(1))
    expect(sync.syncing).toBe(true)
    finish(summary({ sent: 1 }))
    expect(await first).toEqual(await second) // the same run's outcome
    // One follow-up run for the triggers that came in meanwhile (merged), after the first.
    await vi.waitFor(() => expect(native.run).toHaveBeenCalledTimes(2))
    expect(native.run.mock.calls[1][0]).toMatchObject({ manual: true })
    finish(summary())
    await vi.waitFor(() => expect(sync.syncing).toBe(false))
    expect(native.run).toHaveBeenCalledTimes(2)
    expect(most).toBe(1)
  })

  it('asks the server again first, then sends only what the person may still do there', async () => {
    const { auth, workspace } = signedIn()
    native.run.mockResolvedValue(summary())
    await useSyncStore().sync({ manual: true })
    expect(auth.ensureSessionChecked).toHaveBeenCalledWith({ maxAgeMs: 0 })
    expect(workspace.refreshAccess).toHaveBeenCalledWith({ minIntervalMs: 0 })
    const { denial, isCurrent, userId, manual } = native.run.mock.calls[0][0]
    expect({ userId, manual }).toEqual({ userId: 'u-1', manual: true })
    expect(isCurrent()).toBe(true)

    workspace.projects = [{ id: 'p-web', key: 'WEB', memberIds: ['u-1'] }]
    workspace.permissionsByProject = { 'p-web': ['tasks.update'] }
    expect(denial({ entity: 'task', operation: 'update', projectId: 'p-web' })).toBe('')
    expect(denial({ entity: 'task', operation: 'create', projectId: 'p-web' })).toMatch(/no longer allows/)
    expect(denial({ entity: 'task', operation: 'update', projectId: 'p-gone' })).toMatch(/no longer have access/)

    auth.user = { id: 'u-2' } // someone else now
    expect(isCurrent()).toBe(false)
  })

  it('reloads every page after sending something', async () => {
    signedIn()
    native.run.mockResolvedValue(summary({ sent: 2 }))
    const live = useLiveStore()
    const resync = vi.spyOn(live, 'resync').mockImplementation(() => {})
    await useSyncStore().sync()
    expect(resync).toHaveBeenCalledTimes(1)
    expect(useSyncStore().lastSyncedAt).not.toBeNull()
  })

  it('never decides on a workspace that isn’t loaded (at start-up): no run, nothing marked', async () => {
    const { workspace } = signedIn()
    workspace.status = 'loading'
    native.run.mockResolvedValue(summary())
    expect(await useSyncStore().sync()).toBeNull()
    expect(workspace.ensureLoaded).toHaveBeenCalled()
    expect(native.run).not.toHaveBeenCalled()
  })

  it('runs once more after a run when a trigger came in during it', async () => {
    signedIn()
    let finish
    native.run.mockReturnValueOnce(new Promise((resolve) => (finish = resolve))).mockResolvedValue(summary())
    const sync = useSyncStore()
    const first = sync.sync()
    await vi.waitFor(() => expect(native.run).toHaveBeenCalledTimes(1))
    sync.sync({ retryNow: true }) // e.g. back online while the run was ending
    finish(summary())
    await first
    await vi.waitFor(() => expect(native.run).toHaveBeenCalledTimes(2))
    expect(native.run.mock.calls[1][0]).toMatchObject({ retryNow: true })
  })

})

describe('sync store: what the person sees (Step 9)', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    native.run.mockReset()
    native.readSyncQueue.mockReset()
  })

  const queue = (operations, lastSentAt = null) => ({ operations, mappings: [], lastSentAt })
  const blocked = { id: 'op-1', entityId: 't-1', status: 'blocked_authorization', nextAttemptAt: null }

  it('says access changed once, not again on every run while the change stays blocked', async () => {
    signedIn()
    const { useToastStore } = await import('./toastStore.js')
    const toast = useToastStore()
    native.run.mockResolvedValue(summary({ blocked: 1 }))
    native.readSyncQueue
      .mockResolvedValueOnce(queue([])) // first run: before
      .mockResolvedValueOnce(queue([blocked])) // first run: after
      .mockResolvedValue(queue([blocked])) // later runs: before and after, unchanged
    const sync = useSyncStore()
    await sync.sync()
    const access = () => toast.toasts.filter((item) => item.message.startsWith('Your access has changed'))
    expect(access()).toHaveLength(1)
    toast.dismiss(access()[0].id)
    await sync.sync()
    expect(access()).toHaveLength(0)
  })

  it('counts the changes in each state, finds a record’s change by its id, and keeps when changes last reached the server', async () => {
    signedIn()
    native.readSyncQueue.mockResolvedValue(queue([
      { id: 'op-1', entityId: 't-1', status: 'pending' },
      { id: 'op-2', entityId: 't-2', status: 'conflict' },
      { id: 'op-3', entityId: 't-3', status: 'failed_retryable', nextAttemptAt: '2026-11-19T10:00:00.000Z' },
      { id: 'op-4', entityId: 't-4', status: 'failed_retryable', nextAttemptAt: null },
      blocked,
    ], '2026-11-19T08:00:00.000Z'))
    const sync = useSyncStore()
    await sync.refresh()
    expect(sync.counts).toEqual({ waiting: 1, syncing: 0, retrying: 1, failed: 1, conflict: 1, access: 1 })
    expect(sync.byEntity.get('t-2').id).toBe('op-2')
    expect(sync.lastSentAt).toBe('2026-11-19T08:00:00.000Z') // read back from the phone (survives a restart)
    sync.openPanel('op-2')
    expect([sync.panelOpen, sync.focusId]).toEqual([true, 'op-2'])
  })
})

describe('sync store: reading the queue', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    native.readSyncQueue.mockReset()
  })

  it('never lets an older read that finishes last overwrite a newer one', async () => {
    signedIn()
    native.readSyncQueue.mockResolvedValueOnce({ operations: [], mappings: [] })
    await useSyncStore().refresh() // the module is loaded: the two reads below start in order
    // Each read answers when told, in the order the reads reached the database.
    const pending = []
    native.readSyncQueue.mockImplementation(() => new Promise((resolve) => pending.push(resolve)))
    const sync = useSyncStore()
    const first = sync.refresh()
    const second = sync.refresh() // e.g. right after another save
    await vi.waitFor(() => expect(pending).toHaveLength(2))
    pending[1]({ operations: [{ id: 'op-2', entityId: 't-2', status: 'pending' }], mappings: [] }) // the newer read answers first
    pending[0]({ operations: [], mappings: [] }) // the older one last
    await Promise.all([first, second])
    expect(sync.operations.map((op) => op.id)).toEqual(['op-2'])
  })
})
