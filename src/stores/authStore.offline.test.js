import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { ApiError } from '@/services/http.js'

// The Android app (or a browser, per test), with the server and the phone's offline access faked.
const platform = vi.hoisted(() => ({ native: true }))
vi.mock('@/platform/platform.js', () => ({ isNativeApp: () => platform.native, apiBaseUrl: () => '' }))

const service = vi.hoisted(() => ({
  fetchSession: vi.fn(),
  signIn: vi.fn(),
  signOut: vi.fn(async () => {}),
  unlockOffline: vi.fn(),
  offlineStatus: vi.fn(),
  offlineStillValid: vi.fn(async () => true),
  rememberOffline: vi.fn(async () => {}),
  forgetOffline: vi.fn(async () => {}),
}))
vi.mock('@/services/authService.js', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, ...service }
})

const { AUTH_STATES, CONNECTION, useAuthStore } = await import('./authStore.js')
const { useWorkspaceStore } = await import('./workspaceStore.js')

const T0 = Date.parse('2026-11-10T08:00:00Z')
const alex = { id: 'u-3', name: 'Alex Rivera', role: 'member' }
const online = (user = alex) => ({ authenticated: true, user, permissions: ['tasks.view'] })
const unreachable = () => new ApiError('DevFlow’s server didn’t answer.', { status: 0 })
const snapshot = {
  session: { authenticated: true, user: alex, permissions: ['tasks.view'] },
  users: [{ id: 'u-3', name: 'Alex Rivera' }],
  projects: [{ id: 'p-web', key: 'WEB', name: 'Web', memberIds: ['u-3'] }],
  permissionsByProject: { 'p-web': ['projects.view', 'tasks.view', 'bugs.view'] },
  workspaceName: 'Acme',
}
const opened = { snapshot, verifiedAt: T0, expiresAt: T0 + 7 * 86_400_000 }

let listeners
beforeEach(() => {
  // The phone's clock is T0 in every test, so the 7 days of offline access never run out with the real date.
  // Only Date is faked: tests that need timers fake them themselves.
  vi.useFakeTimers({ now: T0, toFake: ['Date'] })
  setActivePinia(createPinia())
  platform.native = true
  listeners = {}
  vi.stubGlobal('window', {
    addEventListener: (name, handler) => (listeners[name] = handler),
    removeEventListener: (name) => delete listeners[name],
    location: { assign: vi.fn() },
  })
  vi.stubGlobal('localStorage', { getItem: () => null, setItem: () => {} })
  for (const fn of Object.values(service)) fn.mockReset()
  service.signOut.mockResolvedValue()
  service.offlineStillValid.mockResolvedValue(true)
  service.forgetOffline.mockResolvedValue()
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

async function openedOffline() {
  service.fetchSession.mockRejectedValueOnce(unreachable())
  service.unlockOffline.mockResolvedValueOnce(opened)
  const auth = useAuthStore()
  await auth.ensureSessionChecked()
  return auth
}

describe('signing in offline (Android app)', () => {
  it('opens with the last snapshot after the phone’s lock when the server can’t be reached', async () => {
    const auth = await openedOffline()
    const workspace = useWorkspaceStore()
    expect(service.unlockOffline).toHaveBeenCalledTimes(1)
    expect(auth.authState).toBe(AUTH_STATES.OFFLINE)
    expect(auth.isOffline).toBe(true)
    expect(auth.user).toEqual(alex)
    expect(auth.permissions).toEqual(['tasks.view'])
    expect(auth.offlineVerifiedAt).toBe(T0)
    expect(workspace.status).toBe('ready')
    expect(workspace.projects.map((p) => p.key)).toEqual(['WEB'])
    // The same module rules as online, on the snapshot: QA Center needs qa.view in some project.
    expect(auth.canOpenModule('issues')).toBe(true)
    expect(auth.canOpenModule('qa')).toBe(false)
    expect(auth.canIn('p-web', 'tasks.update')).toBe(false) // never more than the snapshot
  })

  it('stays signed out, saying why, when offline access can’t open', async () => {
    for (const [problem, state] of [
      ['none', AUTH_STATES.SIGNED_OUT],
      ['no-lock', AUTH_STATES.SIGNED_OUT],
      ['cancelled', AUTH_STATES.SIGNED_OUT],
      ['expired', AUTH_STATES.EXPIRED],
    ]) {
      setActivePinia(createPinia())
      service.fetchSession.mockRejectedValueOnce(unreachable())
      service.unlockOffline.mockRejectedValueOnce(Object.assign(new Error('no'), { problem }))
      const auth = useAuthStore()
      await auth.ensureSessionChecked()
      expect(auth.isSignedIn).toBe(false)
      expect(auth.offlineProblem).toBe(problem)
      expect(auth.authState).toBe(state)
      expect(useWorkspaceStore().status).toBe('idle')
    }
  })

  it('also tries offline when the server is up but failing (5xx)', async () => {
    service.fetchSession.mockRejectedValueOnce(new ApiError('Bad gateway', { status: 502 }))
    service.unlockOffline.mockResolvedValueOnce(opened)
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    expect(auth.isOffline).toBe(true)
  })

  it('never opens offline in a browser', async () => {
    platform.native = false
    service.fetchSession.mockRejectedValueOnce(unreachable())
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    expect(service.unlockOffline).not.toHaveBeenCalled()
    expect(auth.authState).toBe(AUTH_STATES.SIGNED_OUT)
  })

  it('never opens offline when the server answers that the person is signed out', async () => {
    service.fetchSession.mockResolvedValueOnce({ authenticated: false, user: null, permissions: [] })
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    expect(service.unlockOffline).not.toHaveBeenCalled()
    expect(auth.isSignedIn).toBe(false)
  })

  it('online, records when the server confirmed the session (for renewing offline access)', async () => {
    vi.useFakeTimers({ now: T0 })
    service.fetchSession.mockResolvedValueOnce(online())
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    expect(auth.authState).toBe(AUTH_STATES.ONLINE)
    expect(auth.lastVerifiedAt).toBe(T0)
  })
})

describe('while offline (Android app)', () => {
  it('never holds a page up for the server: asks again in the background', async () => {
    vi.useFakeTimers({ now: T0 })
    const auth = await openedOffline()
    service.fetchSession.mockReturnValue(new Promise(() => {})) // the server hangs
    vi.setSystemTime(T0 + 61_000)
    await auth.ensureSessionChecked({ maxAgeMs: 30_000 }) // resolves at once
    expect(auth.isOffline).toBe(true)
    expect(auth.revalidating).toBe(true)
    expect(service.fetchSession).toHaveBeenCalledTimes(2)
  })

  it('goes back online when the server answers, and loads the workspace again', async () => {
    const auth = await openedOffline()
    const workspace = useWorkspaceStore()
    workspace.refreshWorkspace = vi.fn()
    service.fetchSession.mockResolvedValueOnce({ ...online(), permissions: ['tasks.view', 'projects.create'] })
    await auth.revalidate()
    expect(auth.authState).toBe(AUTH_STATES.ONLINE)
    expect(auth.permissions).toEqual(['tasks.view', 'projects.create'])
    expect(workspace.refreshWorkspace).toHaveBeenCalled()
    expect(listeners.online).toBeUndefined() // stopped watching for the network
  })

  it('signs out when the server ended the sign-in meanwhile (revoked, deactivated, password changed)', async () => {
    const auth = await openedOffline()
    const ended = vi.fn()
    auth.onSessionEnded(ended)
    service.fetchSession.mockResolvedValueOnce({ authenticated: false, user: null, permissions: [] })
    await auth.revalidate()
    expect(service.forgetOffline).toHaveBeenCalled()
    expect(auth.isSignedIn).toBe(false)
    expect(ended).toHaveBeenCalledWith('expired')
  })

  it('signs out when the server answers for someone else', async () => {
    const auth = await openedOffline()
    const ended = vi.fn()
    auth.onSessionEnded(ended)
    service.fetchSession.mockResolvedValueOnce(online({ id: 'u-9', name: 'Someone else' }))
    await auth.revalidate()
    expect(auth.isSignedIn).toBe(false)
    expect(ended).toHaveBeenCalledWith('expired')
  })

  it('stays offline while the server can’t be reached, until the 7 days run out', async () => {
    const auth = await openedOffline()
    const ended = vi.fn()
    auth.onSessionEnded(ended)
    service.fetchSession.mockRejectedValue(unreachable())
    await auth.revalidate()
    expect(auth.isOffline).toBe(true)
    service.offlineStillValid.mockResolvedValueOnce(false)
    await auth.revalidate()
    expect(auth.authState).toBe(AUTH_STATES.EXPIRED)
    expect(ended).toHaveBeenCalledWith('offline-expired')
    expect(service.forgetOffline).not.toHaveBeenCalled() // whose it was stays, for the sign-in page
  })

  it('asks again when the network comes back', async () => {
    const auth = await openedOffline()
    service.fetchSession.mockResolvedValueOnce(online())
    useWorkspaceStore().refreshWorkspace = vi.fn()
    await listeners.online()
    expect(auth.authState).toBe(AUTH_STATES.ONLINE)
  })

  it('signing out works offline: stays in offline mode until the reload, with no more checks', async () => {
    vi.useFakeTimers({ now: T0 })
    const auth = await openedOffline()
    let finish
    service.signOut.mockReturnValueOnce(new Promise((resolve) => (finish = resolve)))
    const signingOut = auth.signOut()
    // Meanwhile: still offline (pages don't start loading), no background checks, no network listener.
    expect(auth.signingOut).toBe(true)
    expect(auth.isOffline).toBe(true)
    expect(listeners.online).toBeUndefined()
    vi.advanceTimersByTime(5 * 60_000)
    expect(service.fetchSession).toHaveBeenCalledTimes(1) // only the first check
    await auth.revalidate()
    expect(service.fetchSession).toHaveBeenCalledTimes(1)
    finish()
    await signingOut
    expect(window.location.assign).toHaveBeenCalledWith('/login?reason=signed-out')
  })

  it('ends right when the 7 days run out, without waiting for the server', async () => {
    vi.useFakeTimers({ now: T0 })
    const auth = await openedOffline()
    const ended = vi.fn()
    auth.onSessionEnded(ended)
    vi.setSystemTime(opened.expiresAt)
    await auth.ensureSessionChecked({ maxAgeMs: 30_000 })
    expect(ended).toHaveBeenCalledWith('offline-expired')
    expect(auth.authState).toBe(AUTH_STATES.EXPIRED)
    expect(service.fetchSession).toHaveBeenCalledTimes(1) // the server wasn't needed for that
  })

  it('ends at the 7 days by itself, even with nothing happening in the app', async () => {
    vi.useFakeTimers({ now: opened.expiresAt - 10 * 60_000 })
    const auth = await openedOffline()
    const ended = vi.fn()
    auth.onSessionEnded(ended)
    service.fetchSession.mockReturnValue(new Promise(() => {})) // the server hangs meanwhile
    await vi.advanceTimersByTimeAsync(11 * 60_000)
    expect(ended).toHaveBeenCalledWith('offline-expired')
  })

  it('treats an answer that isn’t a session (a captive portal) as no answer', async () => {
    const auth = await openedOffline()
    service.fetchSession.mockResolvedValueOnce('<html>Sign in to the Wi-Fi</html>')
    await auth.revalidate()
    expect(auth.isOffline).toBe(true)
    expect(service.forgetOffline).not.toHaveBeenCalled()
  })

  it('back online: the sign-in page error is cleared and the workspace settings load again', async () => {
    const auth = await openedOffline()
    const workspace = useWorkspaceStore()
    workspace.refreshWorkspace = vi.fn()
    workspace.loadSettings = vi.fn()
    expect(auth.error).toBeNull() // cleared when offline access opened
    service.fetchSession.mockResolvedValueOnce(online())
    await auth.revalidate()
    expect(workspace.loadSettings).toHaveBeenCalled()
    expect(auth.error).toBeNull()
  })
})

describe('the previous person’s workspace never carries over', () => {
  it('is forgotten when the session ends without a reload (offline expiry, server ended it, 401)', async () => {
    const auth = await openedOffline()
    const workspace = useWorkspaceStore()
    expect(workspace.loadedFor).toBe('u-3')
    expect(workspace.loadedAt).toBe(0) // the snapshot is not fresh server data
    service.fetchSession.mockResolvedValueOnce({ authenticated: false, user: null, permissions: [] })
    await auth.revalidate()
    expect(workspace.status).toBe('idle')
    expect(workspace.projects).toEqual([])
    expect(workspace.permissionsByProject).toEqual({})
  })

  it('a startup answer for an unexpected person (e.g. a malformed 200) opens nothing', async () => {
    service.fetchSession.mockResolvedValueOnce(null)
    service.unlockOffline.mockRejectedValueOnce(Object.assign(new Error('no'), { problem: 'none' }))
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    expect(service.unlockOffline).toHaveBeenCalled() // treated as "no answer", so offline access is tried
    expect(auth.isSignedIn).toBe(false)
  })

  it('the server saying "signed out" at a check removes offline access', async () => {
    service.fetchSession.mockResolvedValueOnce({ authenticated: false, user: null, permissions: [] })
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    expect(service.forgetOffline).toHaveBeenCalled()
  })
})

describe('online, then the server stops answering (Android app)', () => {
  it('carries on offline without asking for the lock again, if this phone has offline access', async () => {
    service.fetchSession.mockResolvedValueOnce(online())
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    service.fetchSession.mockRejectedValueOnce(unreachable())
    service.offlineStatus.mockResolvedValueOnce({ state: 'available', userId: 'u-3', verifiedAt: T0, expiresAt: T0 + 86_400_000 })
    await auth.ensureSessionChecked({ maxAgeMs: 0 })
    expect(auth.isOffline).toBe(true)
    expect(service.unlockOffline).not.toHaveBeenCalled()
  })

  it('ends the session when offline access ran out meanwhile (resumed days later)', async () => {
    service.fetchSession.mockResolvedValueOnce(online())
    const auth = useAuthStore()
    const ended = vi.fn()
    auth.onSessionEnded(ended)
    await auth.ensureSessionChecked()
    service.fetchSession.mockRejectedValueOnce(unreachable())
    service.offlineStatus.mockResolvedValueOnce({ state: 'expired', userId: 'u-3' })
    await auth.ensureSessionChecked({ maxAgeMs: 0 })
    expect(ended).toHaveBeenCalledWith('offline-expired')
    expect(auth.isSignedIn).toBe(false)
  })

  it('never carries on with someone else’s offline access', async () => {
    service.fetchSession.mockResolvedValueOnce(online())
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    service.fetchSession.mockRejectedValueOnce(unreachable())
    service.offlineStatus.mockResolvedValueOnce({ state: 'available', userId: 'u-9', verifiedAt: T0, expiresAt: T0 + 1 })
    await auth.ensureSessionChecked({ maxAgeMs: 0 })
    expect(auth.isOffline).toBe(false)
  })

  it('stays as it was without offline access (no screen lock)', async () => {
    service.fetchSession.mockResolvedValueOnce(online())
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    service.fetchSession.mockRejectedValueOnce(unreachable())
    service.offlineStatus.mockResolvedValueOnce({ state: 'no-lock' })
    await auth.ensureSessionChecked({ maxAgeMs: 0 })
    expect(auth.authState).toBe(AUTH_STATES.ONLINE)
  })

  it('a 401 from the API ends offline access too', async () => {
    service.fetchSession.mockResolvedValueOnce(online())
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    auth.markSessionEnded()
    expect(auth.isSignedIn).toBe(false)
    expect(service.forgetOffline).toHaveBeenCalled()
  })
})

describe('connection status (Step 9)', () => {
  it('tells no network from a server that does not answer, while offline', async () => {
    const auth = await openedOffline()
    expect(auth.connection).toBe(CONNECTION.BACKEND_UNAVAILABLE) // the phone has a network
    listeners.offline()
    expect(auth.connection).toBe(CONNECTION.OFFLINE)
  })

  it('is online once the server answered, and asks for sign-in when signed out', async () => {
    service.fetchSession.mockResolvedValueOnce(online())
    const auth = useAuthStore()
    expect(auth.connection).toBe(CONNECTION.CHECKING)
    await auth.ensureSessionChecked()
    expect(auth.connection).toBe(CONNECTION.ONLINE)
    auth.markSessionEnded()
    expect(auth.connection).toBe(CONNECTION.AUTHENTICATION_REQUIRED)
  })

  it('asks the server right away when the network goes while online, at most every 10 seconds', async () => {
    service.fetchSession.mockResolvedValue(online())
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    expect(service.fetchSession).toHaveBeenCalledTimes(1)
    listeners.offline()
    expect(auth.connection).toBe(CONNECTION.CHECKING) // never "offline" before the server stops answering
    listeners.offline() // a flapping network: no second check
    await vi.waitFor(() => expect(service.fetchSession).toHaveBeenCalledTimes(2))
    // The server answered: online again, not stuck on "checking".
    await vi.waitFor(() => expect(auth.connection).toBe(CONNECTION.ONLINE))
    expect(service.fetchSession).toHaveBeenCalledTimes(2)
  })

  it('without offline access (no screen lock), no answer says offline or server unavailable, never “checking” for ever', async () => {
    service.fetchSession.mockResolvedValueOnce(online())
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    service.offlineStatus.mockResolvedValue({ state: 'no-lock' })
    service.fetchSession.mockRejectedValue(unreachable())

    listeners.offline() // the phone lost its network: asked at once
    expect(auth.connection).toBe(CONNECTION.CHECKING)
    await vi.waitFor(() => expect(auth.connection).toBe(CONNECTION.OFFLINE))
    expect(auth.authState).toBe(AUTH_STATES.ONLINE) // still the same session, not offline mode

    // The network is back but the server still doesn't answer: server unavailable.
    vi.setSystemTime(T0 + 11_000)
    listeners.online()
    await vi.waitFor(() => expect(service.fetchSession).toHaveBeenCalledTimes(3))
    await vi.waitFor(() => expect(auth.connection).toBe(CONNECTION.BACKEND_UNAVAILABLE))

    await new Promise((resolve) => setTimeout(resolve, 10)) // that check is over

    // The server answers again: online.
    service.fetchSession.mockResolvedValue(online())
    await auth.ensureSessionChecked({ maxAgeMs: 0 })
    expect(auth.connection).toBe(CONNECTION.ONLINE)
    expect(auth.serverUnreachable).toBe(false)
  })

  it('the network coming back asks the server again only after it was unreached, at most every 10 seconds', async () => {
    service.fetchSession.mockResolvedValue(online())
    const auth = useAuthStore()
    await auth.ensureSessionChecked()
    listeners.online() // never unreached: nothing asked
    expect(service.fetchSession).toHaveBeenCalledTimes(1)

    service.offlineStatus.mockResolvedValue({ state: 'no-lock' })
    service.fetchSession.mockRejectedValueOnce(unreachable())
    await auth.ensureSessionChecked({ maxAgeMs: 0 })
    expect(auth.serverUnreachable).toBe(true)
    vi.setSystemTime(T0 + 11_000)
    listeners.online()
    listeners.online() // flapping: one check
    await vi.waitFor(() => expect(auth.connection).toBe(CONNECTION.ONLINE))
    expect(service.fetchSession).toHaveBeenCalledTimes(3)
  })
})
