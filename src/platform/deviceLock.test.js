import { describe, expect, it, vi } from 'vitest'
import { createDeviceLock } from './deviceLock.js'

function setUp({ deviceIsSecure = true, authenticate = async () => {}, checkBiometry } = {}) {
  const plugin = {
    checkBiometry: vi.fn(checkBiometry ?? (async () => ({ deviceIsSecure, isAvailable: false }))),
    authenticate: vi.fn(authenticate),
  }
  return { plugin, lock: createDeviceLock(async () => plugin) }
}

const failWith = (code) => async () => {
  throw Object.assign(new Error(code), { code })
}

describe('device lock', () => {
  it('asks for biometrics or the phone’s PIN, pattern or password', async () => {
    const { plugin, lock } = setUp()
    await lock.verify()
    expect(plugin.authenticate).toHaveBeenCalledWith(expect.objectContaining({ allowDeviceCredential: true }))
  })

  it('counts a PIN or pattern without biometrics as a screen lock', async () => {
    const { lock } = setUp({ checkBiometry: async () => ({ isAvailable: false, deviceIsSecure: true }) })
    expect(await lock.isSecure()).toBe(true)
  })

  it('refuses a phone without a screen lock, without a prompt', async () => {
    const { plugin, lock } = setUp({ deviceIsSecure: false })
    expect(await lock.isSecure()).toBe(false)
    await expect(lock.verify()).rejects.toMatchObject({ reason: 'no-lock' })
    expect(plugin.authenticate).not.toHaveBeenCalled()
  })

  it('treats a plugin it can’t ask as no screen lock', async () => {
    const { lock } = setUp({ checkBiometry: async () => { throw new Error('not implemented') } })
    expect(await lock.isSecure()).toBe(false)
  })

  it('tells cancelling, no lock and other failures apart', async () => {
    for (const code of ['userCancel', 'appCancel', 'systemCancel']) {
      await expect(setUp({ authenticate: failWith(code) }).lock.verify()).rejects.toMatchObject({ reason: 'cancelled' })
    }
    await expect(setUp({ authenticate: failWith('noDeviceCredential') }).lock.verify()).rejects.toMatchObject({ reason: 'no-lock' })
    for (const code of ['biometryLockout', 'authenticationFailed', undefined]) {
      await expect(setUp({ authenticate: failWith(code) }).lock.verify()).rejects.toMatchObject({ reason: 'failed' })
    }
  })
})
