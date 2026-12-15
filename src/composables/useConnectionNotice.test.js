import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, nextTick, reactive } from 'vue'
import { CONNECTION } from '@/stores/authStore.js'
import { RESTORED_MS, useConnectionNotice } from './useConnectionNotice.js'

let scope
function setUp(connection = CONNECTION.CHECKING, options = {}) {
  const auth = reactive({ connection })
  scope = effectScope()
  const { restored } = scope.run(() => useConnectionNotice(auth, options))
  const to = async (next) => {
    auth.connection = next
    await nextTick()
  }
  return { auth, restored, to }
}

beforeEach(() => vi.useFakeTimers())
afterEach(() => {
  scope?.stop()
  vi.useRealTimers()
})

describe('"Back online" after reconnecting (Step 9)', () => {
  it('shows for a few seconds once the server answers again after offline, through checking', async () => {
    const { restored, to } = setUp(CONNECTION.ONLINE)
    await to(CONNECTION.OFFLINE)
    await to(CONNECTION.CHECKING) // Reconnect, or the network came back
    expect(restored.value).toBe(false)
    await to(CONNECTION.ONLINE)
    expect(restored.value).toBe(true)
    vi.advanceTimersByTime(RESTORED_MS - 1)
    expect(restored.value).toBe(true)
    vi.advanceTimersByTime(1)
    expect(restored.value).toBe(false)
  })

  it('also after the server was out of reach with the network on', async () => {
    const { restored, to } = setUp(CONNECTION.BACKEND_UNAVAILABLE)
    await to(CONNECTION.ONLINE)
    expect(restored.value).toBe(true)
  })

  it('never on start-up (checking, then online), nor when online stays online', async () => {
    const { restored, to } = setUp(CONNECTION.CHECKING)
    await to(CONNECTION.ONLINE)
    expect(restored.value).toBe(false)
    await to(CONNECTION.CHECKING) // e.g. the phone's network blipped while online
    await to(CONNECTION.ONLINE)
    expect(restored.value).toBe(false)
  })

  it('never for signing in again (the session ended while offline)', async () => {
    const { restored, to } = setUp(CONNECTION.OFFLINE)
    await to(CONNECTION.AUTHENTICATION_REQUIRED)
    await to(CONNECTION.ONLINE)
    expect(restored.value).toBe(false)
  })

  it('goes at once when the connection drops again, and starts over on the next reconnect', async () => {
    const { restored, to } = setUp(CONNECTION.OFFLINE)
    await to(CONNECTION.ONLINE)
    vi.advanceTimersByTime(1000)
    await to(CONNECTION.OFFLINE)
    expect(restored.value).toBe(false)
    await to(CONNECTION.ONLINE)
    vi.advanceTimersByTime(RESTORED_MS - 1)
    expect(restored.value).toBe(true) // a fresh 4 seconds, not what was left of the first
  })

  it('leaves no timer behind when it goes away, and does nothing when disabled (a browser)', async () => {
    const { restored, to } = setUp(CONNECTION.OFFLINE)
    await to(CONNECTION.ONLINE)
    scope.stop()
    expect(restored.value).toBe(false)
    expect(vi.getTimerCount()).toBe(0)

    const browser = setUp(CONNECTION.OFFLINE, { enabled: false })
    await browser.to(CONNECTION.ONLINE)
    expect(browser.restored.value).toBe(false)
  })
})
