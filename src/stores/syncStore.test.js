import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

// The Android app, with the phone's queue and the runner faked.
vi.mock('@/platform/platform.js', () => ({ isNativeApp: () => true, apiBaseUrl: () => '' }))
const native = vi.hoisted(() => ({ run: vi.fn(), readSyncQueue: vi.fn() }))
vi.mock('@/platform/offlineSync.js', () => ({
  createSyncRunner: () => ({ run: native.run }),
  readSyncQueue: native.readSyncQueue,
}))
vi.mock('@/platform/deviceSession.js', () => ({ deviceSession: { signInGeneration: () => 1 } }))

const { useSyncStore } = await import('./syncStore.js')
const { useAuthStore } = await import('./authStore.js')
const { useWorkspaceStore } = await import('./workspaceStore.js')
const { useLiveStore } = await import('./liveStore.js')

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
