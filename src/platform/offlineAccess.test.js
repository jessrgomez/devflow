import { describe, expect, it, vi } from 'vitest'
import { DeviceLockError, LOCK_FAILURES } from './deviceLock.js'
import { OFFLINE_ACCESS_MS, createOfflineAccess, snapshotOf } from './offlineAccess.js'

const SERVER = 'https://devflow.acme.com'
const DAY = 24 * 60 * 60 * 1000
const T0 = Date.parse('2026-11-10T08:00:00Z')

const alex = { id: 'u-3', name: 'Alex Rivera', email: 'alex.rivera@devflow.example', role: 'member' }
const state = (user = alex) => ({
  session: { authenticated: true, user, permissions: ['tasks.view'] },
  users: [
    { id: 'u-1', name: 'Daniel Okafor', initials: 'DO', email: 'daniel@devflow.example', role: 'admin', active: true, removed: false },
    { ...user, initials: 'AR', active: true, removed: false },
  ],
  projects: [{ id: 'p-web', key: 'WEB', name: 'Web', description: 'Secret plans', memberIds: ['u-3'], memberRoles: {}, memberRestrictions: {} }],
  permissionsByProject: { 'p-web': ['tasks.view', 'tasks.update'] },
  workspaceName: 'Acme',
})

function setUp({ secure = true, verify = async () => {} } = {}) {
  const items = new Map()
  const store = {
    getItem: vi.fn(async (key) => (items.has(key) ? items.get(key) : null)),
    setItem: vi.fn(async (key, value) => void items.set(key, value)),
    removeItem: vi.fn(async (key) => void items.delete(key)),
  }
  let time = T0
  const deviceLock = { isSecure: vi.fn(async () => secure), verify: vi.fn(verify) }
  const access = createOfflineAccess({ server: SERVER, storage: async () => store, deviceLock, now: () => time })
  return {
    access, store, items, deviceLock,
    setTime: (value) => { time = value },
    kept: () => (items.has('offlineAccess') ? JSON.parse(items.get('offlineAccess')) : null),
  }
}

describe('offline access: keeping it', () => {
  it('keeps 7 days from the server’s confirmation, with only what the screens need', async () => {
    const { access, kept } = setUp()
    expect(await access.remember({ verifiedAt: T0, ...state() })).toBe(true)
    const entry = kept()
    expect(entry).toMatchObject({ server: SERVER, userId: 'u-3', verifiedAt: T0, expiresAt: T0 + 7 * DAY })
    expect(entry.snapshot.session).toEqual({ authenticated: true, user: alex, permissions: ['tasks.view'] })
    // Other people's emails and project descriptions stay out; no tokens or passwords anywhere.
    expect(entry.snapshot.users.map((u) => u.email)).toEqual([undefined, undefined])
    expect(entry.snapshot.projects[0].description).toBeUndefined()
    expect(JSON.stringify(entry)).not.toMatch(/dfr_|dfa_|password|daniel@/)
  })

  it('keeps nothing usable on a phone without a screen lock, and says so later', async () => {
    const { access, kept, deviceLock } = setUp({ secure: false })
    expect(await access.remember({ verifiedAt: T0, ...state() })).toBe(false)
    expect(kept()).toEqual({ format: 1, server: SERVER, userId: 'u-3', noLock: true })
    expect(await access.status()).toEqual({ state: 'no-lock', userId: 'u-3' })
    await expect(access.unlock()).rejects.toMatchObject({ problem: 'no-lock' })
    expect(deviceLock.verify).not.toHaveBeenCalled()
  })

  it('is never extended offline: only a new confirmation renews it', async () => {
    const { access, setTime, kept } = setUp()
    await access.remember({ verifiedAt: T0, ...state() })
    setTime(T0 + 6 * DAY)
    await access.unlock()
    await access.stillValid()
    expect(kept().expiresAt).toBe(T0 + OFFLINE_ACCESS_MS)
    await access.remember({ verifiedAt: T0 + 6 * DAY, ...state() })
    expect(kept().expiresAt).toBe(T0 + 13 * DAY)
  })
})

describe('offline access: opening it', () => {
  it('opens after the phone’s lock, with the snapshot', async () => {
    const { access, deviceLock } = setUp()
    await access.remember({ verifiedAt: T0, ...state() })
    const opened = await access.unlock()
    expect(deviceLock.verify).toHaveBeenCalledTimes(1)
    expect(opened).toMatchObject({ verifiedAt: T0, expiresAt: T0 + 7 * DAY })
    expect(opened.snapshot.permissionsByProject).toEqual({ 'p-web': ['tasks.view', 'tasks.update'] })
  })

  it('needs a sign-in on this phone first', async () => {
    const { access, deviceLock } = setUp()
    expect(await access.status()).toEqual({ state: 'none' })
    await expect(access.unlock()).rejects.toMatchObject({ problem: 'none' })
    expect(deviceLock.verify).not.toHaveBeenCalled()
  })

  it('stays closed when the phone’s lock isn’t passed', async () => {
    for (const reason of Object.values(LOCK_FAILURES)) {
      const { access } = setUp({ verify: async () => { throw new DeviceLockError(reason, 'no') } })
      await access.remember({ verifiedAt: T0, ...state() })
      await expect(access.unlock()).rejects.toMatchObject({ problem: reason })
    }
    const { access } = setUp({ verify: async () => { throw new Error('plugin crashed') } })
    await access.remember({ verifiedAt: T0, ...state() })
    await expect(access.unlock()).rejects.toMatchObject({ problem: 'failed' })
  })

  it('runs out after 7 days: then only whose it was is kept', async () => {
    const { access, setTime, kept, deviceLock } = setUp()
    await access.remember({ verifiedAt: T0, ...state() })
    setTime(T0 + 7 * DAY - 1)
    expect((await access.status()).state).toBe('available')
    setTime(T0 + 7 * DAY)
    expect(await access.status()).toEqual({ state: 'expired', userId: 'u-3' })
    expect(kept()).toEqual({ format: 1, server: SERVER, userId: 'u-3', expired: true }) // no snapshot left
    await expect(access.unlock()).rejects.toMatchObject({ problem: 'expired' })
    expect(await access.stillValid()).toBe(false)
    expect(deviceLock.verify).not.toHaveBeenCalled()
  })

  it('runs out when the 7 days end while the lock prompt is open', async () => {
    const env = setUp({ verify: async () => env.setTime(T0 + 8 * DAY) })
    await env.access.remember({ verifiedAt: T0, ...state() })
    await expect(env.access.unlock()).rejects.toMatchObject({ problem: 'expired' })
  })

  it('counts a clock set back before the last use as expired', async () => {
    const { access, setTime } = setUp()
    await access.remember({ verifiedAt: T0, ...state() })
    setTime(T0 + 5 * DAY)
    await access.unlock()
    setTime(T0 + 2 * DAY) // set back three days to stretch the 7 days
    expect((await access.status()).state).toBe('expired')
  })

  it('tolerates small clock corrections', async () => {
    const { access, setTime } = setUp()
    await access.remember({ verifiedAt: T0, ...state() })
    setTime(T0 - 60_000)
    expect((await access.status()).state).toBe('available')
  })
})

describe('offline access: damaged, foreign or changed entries', () => {
  const cases = {
    'not JSON': 'garbage{',
    'another server': (e) => ({ ...e, server: 'https://evil.example.com' }),
    'stretched to 30 days': (e) => ({ ...e, expiresAt: e.verifiedAt + 30 * DAY }),
    'someone else’s snapshot': (e) => ({ ...e, userId: 'u-1' }),
    'no snapshot': (e) => ({ ...e, snapshot: null }),
    'an older format': (e) => ({ ...e, format: 0 }),
  }
  for (const [name, change] of Object.entries(cases)) {
    it(`removes ${name}`, async () => {
      const { access, items, kept } = setUp()
      await access.remember({ verifiedAt: T0, ...state() })
      items.set('offlineAccess', typeof change === 'string' ? change : JSON.stringify(change(kept())))
      expect(await access.status()).toEqual({ state: 'none' })
      expect(items.has('offlineAccess')).toBe(false)
    })
  }

  it('removes an entry the Keystore can no longer read (e.g. restored onto another phone)', async () => {
    const { access, store, items } = setUp()
    await access.remember({ verifiedAt: T0, ...state() })
    store.getItem.mockRejectedValueOnce(new Error('javax.crypto.AEADBadTagException'))
    expect(await access.status()).toEqual({ state: 'none' })
    expect(items.has('offlineAccess')).toBe(false)
  })

  it('is gone after forget (signing out, or the server ended the sign-in)', async () => {
    const { access } = setUp()
    await access.remember({ verifiedAt: T0, ...state() })
    await access.forget()
    expect(await access.status()).toEqual({ state: 'none' })
  })

  it('refuses a snapshot without a user or confirmation time', async () => {
    const { access } = setUp()
    await expect(access.remember({ verifiedAt: undefined, ...state() })).rejects.toThrow(TypeError)
    await expect(access.remember({ verifiedAt: T0, ...state({ id: '' }) })).rejects.toThrow(TypeError)
  })
})

describe('snapshotOf', () => {
  it('copies, so later changes to the stores don’t change what was kept', () => {
    const input = state()
    const snapshot = snapshotOf(input)
    input.permissionsByProject['p-web'].push('tasks.assign')
    input.session.permissions.push('users.manage')
    expect(snapshot.permissionsByProject['p-web']).toEqual(['tasks.view', 'tasks.update'])
    expect(snapshot.session.permissions).toEqual(['tasks.view'])
  })
})
