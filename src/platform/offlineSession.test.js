import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createLocalDatabase } from '@/offline/database.js'
import { nodeSqliteAvailable, openNodeSqlite } from '@/offline/nodeSqliteDriver.js'

const sqlite = await nodeSqliteAvailable()
const SERVER = 'https://devflow.acme.com'

// The phone: a real local database (Node's SQLite), secure storage and a screen lock, faked.
const phone = vi.hoisted(() => ({ db: null, items: new Map(), failStatus: false }))
vi.mock('@/offline/localDatabase.js', () => ({
  get localDatabase() {
    return phone.db
  },
}))
vi.mock('./secureStorage.js', () => ({
  loadSecureStorage: async () => ({
    getItem: async (key) => {
      if (phone.failStatus) throw new Error('Keystore unavailable')
      return phone.items.has(key) ? phone.items.get(key) : null
    },
    setItem: async (key, value) => void phone.items.set(key, value),
    removeItem: async (key) => void phone.items.delete(key),
  }),
}))
vi.mock('./deviceLock.js', async (importOriginal) => ({
  ...(await importOriginal()),
  deviceLock: { isSecure: async () => true, verify: async () => {} },
}))
vi.mock('./platform.js', () => ({ apiBaseUrl: () => SERVER, isNativeApp: () => true }))

const session = (id) => ({ authenticated: true, user: { id, name: id }, permissions: ['tasks.view'] })
const state = (id, projectIds = ['p-web']) => ({
  verifiedAt: Date.now(),
  session: session(id),
  users: [{ id, name: id }],
  projects: projectIds.map((pid) => ({ id: pid, key: pid.slice(2).toUpperCase(), name: pid, memberIds: [id] })),
  permissionsByProject: Object.fromEntries(projectIds.map((pid) => [pid, ['projects.view']])),
  workspaceName: 'Acme',
})

let mod
const offlineUser = () => (phone.items.has('offlineAccess') ? JSON.parse(phone.items.get('offlineAccess')).userId : null)
async function putTask(userId, id, projectId = 'p-web') {
  await phone.db.run(
    'INSERT INTO tasks (workspace, user_id, id, project_id, task_key, type, status, payload, cached_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)',
    [SERVER, userId, id, projectId, id, 'task', 'todo', '{}', 'now'],
  )
}
const taskOwners = async () => (await phone.db.query('SELECT user_id, id FROM tasks ORDER BY id')).map((r) => `${r.user_id}:${r.id}`)

beforeEach(async () => {
  phone.db = createLocalDatabase(() => openNodeSqlite())
  phone.items.clear()
  phone.failStatus = false
  vi.resetModules()
  mod = await import('./offlineSession.js') // fresh order queue and `ended` per test
})

describe.skipIf(!sqlite)('local data and offline access around signing in and out', () => {
  it('signing out removes offline access and everyone’s local data', async () => {
    await mod.afterOnlineCheck(state('u-1'))
    await putTask('u-1', 't-1')
    await putTask('u-4', 't-2')
    await mod.afterSignOut()
    expect(phone.items.has('offlineAccess')).toBe(false)
    expect(await taskOwners()).toEqual([])
  })

  it('someone else signing in removes the previous person’s offline access and data', async () => {
    await mod.afterOnlineCheck(state('u-1'))
    await putTask('u-1', 't-1')
    await putTask('u-6', 't-2')
    await mod.afterSignIn('u-6')
    expect(phone.items.has('offlineAccess')).toBe(false)
    expect(await taskOwners()).toEqual(['u-6:t-2'])
  })

  it('the same person signing in again keeps their offline access and data', async () => {
    await mod.afterOnlineCheck(state('u-1'))
    await putTask('u-1', 't-1')
    await mod.afterSignIn('u-1')
    expect(offlineUser()).toBe('u-1')
    expect(await taskOwners()).toEqual(['u-1:t-1'])
  })

  it('removes offline access when whose it is can’t be read', async () => {
    await mod.afterOnlineCheck(state('u-1'))
    phone.failStatus = true
    await mod.afterSignIn('u-6')
    phone.failStatus = false
    expect(phone.items.has('offlineAccess')).toBe(false)
  })

  it('after an online check: offline access renewed, data of projects no longer visible removed', async () => {
    await putTask('u-1', 't-web', 'p-web')
    await putTask('u-1', 't-fld', 'p-fld')
    await mod.afterOnlineCheck(state('u-1', ['p-web']))
    expect(offlineUser()).toBe('u-1')
    expect(await taskOwners()).toEqual(['u-1:t-web'])
  })

  it('the server ending the sign-in removes offline access; the data stays (hidden) for the same person', async () => {
    await mod.afterOnlineCheck(state('u-1'))
    await putTask('u-1', 't-1')
    await mod.afterSessionEnded()
    expect(phone.items.has('offlineAccess')).toBe(false)
    expect(await taskOwners()).toEqual(['u-1:t-1'])
  })

  it('a renewal that was queued before signing out never brings offline access back', async () => {
    const signingOut = mod.afterSignOut()
    const renewing = mod.afterOnlineCheck(state('u-1'))
    await Promise.all([signingOut, renewing])
    expect(phone.items.has('offlineAccess')).toBe(false)
    expect(await mod.offlineStillValid()).toBe(false)
    expect(phone.items.has('offlineAccess')).toBe(false)
    await mod.afterSignIn('u-1') // until someone signs in again
    await mod.afterOnlineCheck(state('u-1'))
    expect(offlineUser()).toBe('u-1')
  })

  it('a validity check never rewrites offline access removed by signing out', async () => {
    await mod.afterOnlineCheck(state('u-1'))
    const checking = mod.offlineStillValid()
    const signingOut = mod.afterSignOut()
    await Promise.all([checking, signingOut])
    expect(phone.items.has('offlineAccess')).toBe(false)
  })
})

describe.skipIf(!sqlite)('saved meetings after an online check (Step 7)', () => {
  async function putSnapshot(userId, projectId, resource = 'meetings') {
    await phone.db.run(
      'INSERT INTO meeting_snapshots (workspace, user_id, resource, scope_key, project_id, payload, cached_at) VALUES (?, ?, ?, ?, ?, ?, ?)',
      [SERVER, userId, resource, projectId, projectId, '[]', new Date().toISOString()],
    )
  }
  const kept = async () =>
    (await phone.db.query('SELECT user_id, project_id FROM meeting_snapshots ORDER BY user_id, project_id')).map(
      (row) => `${row.user_id}:${row.project_id}`,
    )
  /** The server's answer: these projects, with these permissions in each. */
  const answer = (id, permissionsByProject) => ({
    ...state(id, Object.keys(permissionsByProject)),
    permissionsByProject,
  })

  it('keeps only the projects the server gives meetings.view', async () => {
    for (const projectId of ['p-web', 'p-pay', 'p-ops']) await putSnapshot('u-1', projectId)
    await mod.afterOnlineCheck(
      answer('u-1', { 'p-web': ['meetings.view'], 'p-pay': ['meetings.view'], 'p-ops': ['projects.view'] }),
    )
    expect(await kept()).toEqual(['u-1:p-pay', 'u-1:p-web'])
  })

  it('removes the meetings of a project the answer no longer lists', async () => {
    for (const projectId of ['p-web', 'p-pay']) await putSnapshot('u-1', projectId)
    await mod.afterOnlineCheck(answer('u-1', { 'p-web': ['meetings.view'] }))
    expect(await kept()).toEqual(['u-1:p-web'])
  })

  it('removes them all when the server confirms no project with Meetings', async () => {
    for (const projectId of ['p-web', 'p-pay']) await putSnapshot('u-1', projectId)
    await mod.afterOnlineCheck(answer('u-1', { 'p-web': ['projects.view'], 'p-pay': ['projects.view'] }))
    expect(await kept()).toEqual([])
  })

  it('removes nothing on permissions it can’t read', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    for (const projectId of ['p-web', 'p-pay']) await putSnapshot('u-1', projectId)
    for (const permissionsByProject of [null, undefined, ['meetings.view'], { 'p-web': 'meetings.view' }]) {
      await mod.afterOnlineCheck({ ...state('u-1', ['p-web', 'p-pay']), permissionsByProject })
    }
    expect(await kept()).toEqual(['u-1:p-pay', 'u-1:p-web'])
    expect(warn).toHaveBeenCalledWith('Local data: kept the saved meetings as they are (the permissions couldn’t be read).')
    warn.mockRestore()
  })

  it('never touches another person’s saved meetings', async () => {
    await putSnapshot('u-1', 'p-web')
    await putSnapshot('u-4', 'p-web')
    await putSnapshot('u-4', 'p-pay')
    await mod.afterOnlineCheck(answer('u-1', { 'p-web': ['projects.view'] }))
    expect(await kept()).toEqual(['u-4:p-pay', 'u-4:p-web'])
  })

  it('removes nothing after signing out (the check came too late)', async () => {
    await putSnapshot('u-1', 'p-web')
    await mod.afterSessionEnded()
    await mod.afterOnlineCheck(answer('u-1', {}))
    expect(await kept()).toEqual(['u-1:p-web'])
  })
})
