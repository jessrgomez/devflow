import { afterEach, describe, expect, it, vi } from 'vitest'
import { nextTick, reactive } from 'vue'
import { keepOfflineAccessUpToDate, offlineStateOf } from './offlineSnapshots.js'

const T0 = Date.parse('2026-11-10T08:00:00Z')
const alex = { id: 'u-1', name: 'Alex' }

function setUp(overrides = {}) {
  const auth = reactive({
    isSignedIn: true, mode: 'online', signingOut: false, lastVerifiedAt: T0 + 5000,
    user: alex, permissions: ['tasks.view'], ...overrides.auth,
  })
  const workspace = reactive({
    status: 'ready', loadedAt: T0, loadedFor: 'u-1', users: [alex], projects: [{ id: 'p-web' }],
    permissionsByProject: { 'p-web': ['projects.view'] }, settings: { name: 'Acme' }, ...overrides.workspace,
  })
  return { auth, workspace }
}

afterEach(() => vi.useRealTimers())

describe('what renews offline access', () => {
  it('data the server just sent for the person signed in, dated by the older confirmation', () => {
    const { auth, workspace } = setUp()
    expect(offlineStateOf(auth, workspace)).toMatchObject({ verifiedAt: T0, workspaceName: 'Acme' })
  })

  it('never the offline snapshot itself (not loaded from the server)', () => {
    const { auth, workspace } = setUp({ workspace: { loadedAt: 0 } })
    expect(offlineStateOf(auth, workspace)).toBeNull()
  })

  it('never a previous person’s workspace', () => {
    const { auth, workspace } = setUp({ workspace: { loadedFor: 'u-4' } })
    expect(offlineStateOf(auth, workspace)).toBeNull()
  })

  it('nothing offline, while signing out, or signed out', () => {
    for (const change of [{ mode: 'offline' }, { signingOut: true }, { isSignedIn: false }, { lastVerifiedAt: 0 }]) {
      const { auth, workspace } = setUp({ auth: change })
      expect(offlineStateOf(auth, workspace)).toBeNull()
    }
  })

  it('writes a second after a change, and not when signing out started meanwhile', async () => {
    vi.useFakeTimers()
    const { auth, workspace } = setUp({ workspace: { loadedAt: 0 } })
    const remember = vi.fn(async () => {})
    keepOfflineAccessUpToDate(auth, workspace, { remember })
    workspace.loadedAt = T0 // the workspace arrived from the server
    await nextTick()
    vi.advanceTimersByTime(1000)
    expect(remember).toHaveBeenCalledTimes(1)

    workspace.projects = [{ id: 'p-web' }, { id: 'p-pay' }]
    await nextTick()
    auth.signingOut = true
    await nextTick()
    vi.advanceTimersByTime(1000)
    expect(remember).toHaveBeenCalledTimes(1)
  })
})

describe('after offline access is renewed', () => {
  it('runs afterRemember once the renewal is done, and only then', async () => {
    vi.useFakeTimers()
    const { auth, workspace } = setUp({ workspace: { loadedAt: 0 } })
    const order = []
    const remember = vi.fn(async () => order.push('renewed'))
    const afterRemember = vi.fn(() => order.push('prefetch'))
    keepOfflineAccessUpToDate(auth, workspace, { remember, afterRemember })
    workspace.loadedAt = T0
    await nextTick()
    vi.advanceTimersByTime(1000)
    await vi.waitFor(() => expect(afterRemember).toHaveBeenCalledTimes(1))
    expect(order).toEqual(['renewed', 'prefetch'])
  })

  it('never runs it without a renewal: offline, or a workspace that failed to load', async () => {
    vi.useFakeTimers()
    for (const overrides of [{ auth: { mode: 'offline' } }, { workspace: { status: 'error' } }]) {
      const { auth, workspace } = setUp({ ...overrides, workspace: { loadedAt: 0, ...overrides.workspace } })
      const afterRemember = vi.fn()
      keepOfflineAccessUpToDate(auth, workspace, { remember: async () => {}, afterRemember })
      workspace.loadedAt = T0
      await nextTick()
      vi.advanceTimersByTime(1000)
      await Promise.resolve()
      expect(afterRemember).not.toHaveBeenCalled()
    }
  })
})
