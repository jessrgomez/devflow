import { beforeEach, describe, expect, it, vi } from 'vitest'

// The Android app's sign-in, with the phone's token sign-in and local data faked.
vi.mock('@/platform/platform.js', () => ({ isNativeApp: () => true, apiBaseUrl: () => '' }))
const device = vi.hoisted(() => ({ signIn: vi.fn(), signOut: vi.fn() }))
const local = vi.hoisted(() => ({ othersPendingCount: vi.fn(), afterSignIn: vi.fn() }))
vi.mock('@/platform/deviceSession.js', () => ({ deviceSession: device }))
vi.mock('@/platform/offlineSession.js', () => local)

const { signIn } = await import('./authService.js')
const session = { authenticated: true, user: { id: 'u-2' }, permissions: [] }

describe('signing in on the phone with someone else’s changes not sent (Step 8)', () => {
  beforeEach(() => {
    for (const fn of [...Object.values(device), ...Object.values(local)]) fn.mockReset()
    device.signIn.mockResolvedValue(session)
    device.signOut.mockResolvedValue()
    local.afterSignIn.mockResolvedValue()
  })

  it('stops before deleting them, and undoes the new sign-in', async () => {
    local.othersPendingCount.mockResolvedValue(3)
    await expect(signIn('b@acme.com', 'pw')).rejects.toMatchObject({ code: 'others_unsent_changes', count: 3 })
    expect(device.signOut).toHaveBeenCalledTimes(1)
    expect(local.afterSignIn).not.toHaveBeenCalled()
  })

  it('goes ahead (deleting them) once the person confirms', async () => {
    local.othersPendingCount.mockResolvedValue(3)
    await expect(signIn('b@acme.com', 'pw', { discardOthersChanges: true })).resolves.toBe(session)
    expect(local.afterSignIn).toHaveBeenCalledWith('u-2')
    expect(device.signOut).not.toHaveBeenCalled()
  })

  it('signs in as usual when there are none', async () => {
    local.othersPendingCount.mockResolvedValue(0)
    await expect(signIn('b@acme.com', 'pw')).resolves.toBe(session)
    expect(local.afterSignIn).toHaveBeenCalledWith('u-2')
  })

  it('asks too when the phone can’t count them (never deletes without asking)', async () => {
    local.othersPendingCount.mockRejectedValue(new Error('database unavailable'))
    await expect(signIn('b@acme.com', 'pw')).rejects.toMatchObject({ code: 'others_unsent_changes', count: null })
    expect(local.afterSignIn).not.toHaveBeenCalled()
  })

})
