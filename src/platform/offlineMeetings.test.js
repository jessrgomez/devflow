import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createLocalDatabase } from '@/offline/database.js'
import { nodeSqliteAvailable, openNodeSqlite } from '@/offline/nodeSqliteDriver.js'

const sqlite = await nodeSqliteAvailable()
const SERVER = 'https://devflow.acme.com'

// The phone: a real local database (Node's SQLite); secure storage and the screen lock faked.
const phone = vi.hoisted(() => ({ db: null, items: new Map(), server: 'https://devflow.acme.com' }))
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
vi.mock('./platform.js', () => ({ apiBaseUrl: () => phone.server, isNativeApp: () => true }))

const meetings = [{ id: 'mtg-web-review', projectId: 'p-web', title: 'Sprint review prep' }]
const attachments = {
  meetingId: 'mtg-web-review',
  canUpload: true,
  attachments: [
    {
      id: 'ma-1',
      meetingId: 'mtg-web-review',
      name: 'Demo notes.pdf',
      size: 1200,
      uploadedById: 'u-4',
      createdAt: '2026-12-03T14:00:00.000Z',
      url: '/api/meeting-attachments/ma-1',
      downloadUrl: '/api/meeting-attachments/ma-1?download=true',
      preview: 'pdf',
      canDelete: true,
    },
  ],
}

let offlineMeetings
let session
beforeEach(async () => {
  phone.db = createLocalDatabase(() => openNodeSqlite())
  phone.items.clear()
  phone.server = SERVER
  vi.resetModules() // a fresh order queue per test
  session = await import('./offlineSession.js')
  offlineMeetings = await import('./offlineMeetings.js')
})

describe.skipIf(!sqlite)('Meetings on the phone, read-only (Step 1A)', () => {
  it('keeps an answer and reads it back with when it was kept, newest replacing the one before', async () => {
    const request = { resource: 'meetings', scopeKey: 'p-web', projectId: 'p-web' }
    const keptAt = await offlineMeetings.keepMeetingSnapshot('u-1', { ...request, payload: meetings })
    expect(await offlineMeetings.readMeetingSnapshot('u-1', request)).toEqual({ projectId: 'p-web', payload: meetings, cachedAt: keptAt })

    await offlineMeetings.keepMeetingSnapshot('u-1', { ...request, payload: [] })
    expect((await offlineMeetings.readMeetingSnapshot('u-1', request)).payload).toEqual([])
    expect(await offlineMeetings.readMeetingSnapshot('u-1', { resource: 'meetings', scopeKey: 'p-pay' })).toBeNull()
  })

  it('keeps attachments as metadata only: no links, no preview, nothing to delete', async () => {
    const request = { resource: 'attachments', scopeKey: 'mtg-web-review', projectId: 'p-web' }
    await offlineMeetings.keepMeetingSnapshot('u-1', { ...request, payload: attachments })
    const [file] = (await offlineMeetings.readMeetingSnapshot('u-1', request)).payload.attachments
    expect(file).toMatchObject({ name: 'Demo notes.pdf', size: 1200, uploadedById: 'u-4' })
    expect(file).toMatchObject({ url: null, downloadUrl: null, preview: null, canDelete: false })
    const raw = await phone.db.query('SELECT payload FROM meeting_snapshots')
    expect(raw[0].payload).not.toContain('/api/meeting-attachments')
  })

  it('lists the kept answers of one kind, optionally of one project', async () => {
    await offlineMeetings.keepMeetingSnapshot('u-1', { resource: 'past', scopeKey: 'p-web|latest', projectId: 'p-web', payload: { items: [1] } })
    await offlineMeetings.keepMeetingSnapshot('u-1', { resource: 'past', scopeKey: 'p-pay|latest', projectId: 'p-pay', payload: { items: [2] } })
    expect((await offlineMeetings.readMeetingSnapshots('u-1', { resource: 'past' })).map((row) => row.scopeKey).sort()).toEqual([
      'p-pay|latest',
      'p-web|latest',
    ])
    expect(await offlineMeetings.readMeetingSnapshots('u-1', { resource: 'past', projectId: 'p-web' })).toMatchObject([
      { scopeKey: 'p-web|latest', payload: { items: [1] } },
    ])
  })

  it('keeps each person’s and each server’s copy apart', async () => {
    const request = { resource: 'decisions', scopeKey: 'p-web', projectId: 'p-web' }
    await offlineMeetings.keepMeetingSnapshot('u-1', { ...request, payload: { items: ['alex'] } })
    expect(await offlineMeetings.readMeetingSnapshot('u-2', request)).toBeNull()
    expect(await offlineMeetings.readMeetingSnapshots('u-2', { resource: 'decisions' })).toEqual([])

    phone.server = 'https://other.example.com'
    vi.resetModules()
    const elsewhere = await import('./offlineMeetings.js')
    expect(await elsewhere.readMeetingSnapshot('u-1', request)).toBeNull()
  })

  it('reads and keeps nothing for someone no longer signed in', async () => {
    const request = { resource: 'meetings', scopeKey: 'p-web', projectId: 'p-web' }
    await expect(offlineMeetings.keepMeetingSnapshot('u-1', { ...request, payload: [] }, () => false)).rejects.toMatchObject({
      code: 'signed_out',
    })
    await offlineMeetings.keepMeetingSnapshot('u-1', { ...request, payload: meetings })
    await expect(offlineMeetings.readMeetingSnapshot('u-1', request, () => false)).rejects.toMatchObject({ code: 'signed_out' })
  })

  it('is gone after signing out, and nothing is kept until someone signs in again', async () => {
    const request = { resource: 'meetings', scopeKey: 'p-web', projectId: 'p-web' }
    await offlineMeetings.keepMeetingSnapshot('u-1', { ...request, payload: meetings })
    await session.afterSignOut()
    expect(await phone.db.query('SELECT COUNT(*) AS n FROM meeting_snapshots')).toEqual([{ n: 0 }])
    await expect(offlineMeetings.keepMeetingSnapshot('u-1', { ...request, payload: meetings })).rejects.toMatchObject({
      code: 'signed_out',
    })
    await session.afterSignIn('u-1')
    await offlineMeetings.keepMeetingSnapshot('u-1', { ...request, payload: meetings })
    expect(await offlineMeetings.readMeetingSnapshot('u-1', request)).not.toBeNull()
  })

  it('removes another person’s copy when someone else signs in', async () => {
    const request = { resource: 'meetings', scopeKey: 'p-web', projectId: 'p-web' }
    await offlineMeetings.keepMeetingSnapshot('u-1', { ...request, payload: meetings })
    await session.afterSignIn('u-2')
    expect(await phone.db.query('SELECT COUNT(*) AS n FROM meeting_snapshots')).toEqual([{ n: 0 }])
  })

  it('refuses kinds that aren’t registered, keeping what was there', async () => {
    await offlineMeetings.keepMeetingSnapshot('u-1', { resource: 'meetings', scopeKey: 'p-web', projectId: 'p-web', payload: meetings })
    await expect(
      offlineMeetings.keepMeetingSnapshot('u-1', { resource: 'tasks', scopeKey: 'p-web', projectId: 'p-web', payload: [] }),
    ).rejects.toMatchObject({ code: 'unknown_resource' })
    await expect(offlineMeetings.readMeetingSnapshot('u-1', { resource: 'tasks', scopeKey: 'p-web' })).rejects.toMatchObject({
      code: 'unknown_resource',
    })
    expect((await offlineMeetings.readMeetingSnapshot('u-1', { resource: 'meetings', scopeKey: 'p-web' })).payload).toEqual(meetings)
  })
})
