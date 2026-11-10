import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { SESSION_ENDED_CLOSE_CODE, createLiveConnection, useLiveAddress } from './liveService.js'

/** Stands in for the browser's WebSocket; the test opens, sends and closes it. */
class FakeWebSocket {
  static instances = []

  constructor(url) {
    this.url = url
    this.closedWith = null
    FakeWebSocket.instances.push(this)
  }

  open() {
    this.onopen?.()
  }

  receive(event) {
    this.onmessage?.({ data: JSON.stringify(event) })
  }

  /** The server or network closes it. */
  drop(code = 1006) {
    this.onclose?.({ code })
  }

  close(code) {
    this.closedWith = code ?? 1000
    this.onclose?.({ code: this.closedWith })
  }
}

const latest = () => FakeWebSocket.instances.at(-1)

describe('live connection', () => {
  let events
  let statuses
  let checkSession
  let connection

  beforeEach(() => {
    vi.useFakeTimers()
    vi.spyOn(Math, 'random').mockReturnValue(0.5) // retry delays without the ±20% spread
    FakeWebSocket.instances = []
    vi.stubGlobal('WebSocket', FakeWebSocket)
    vi.stubGlobal('window', {
      location: { protocol: 'https:', host: 'devflow.example' },
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    })
    events = []
    statuses = []
    checkSession = vi.fn().mockResolvedValue(true)
    connection = createLiveConnection({
      onEvent: (event) => events.push(event.type),
      onStatus: (status) => statuses.push(status),
      checkSession,
    })
    connection.start()
  })

  afterEach(() => {
    connection.stop()
    vi.useRealTimers()
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('connects to /api/live on the same host (wss for https) and passes events on, not pings', () => {
    expect(latest().url).toBe('wss://devflow.example/api/live')
    expect(statuses).toEqual(['connecting'])
    latest().open()
    latest().receive({ type: 'ping' })
    latest().receive({ type: 'task.saved', data: {} })
    expect(statuses.at(-1)).toBe('live')
    expect(events).toEqual(['task.saved'])
  })

  it('reconnects after a drop and asks everyone to reload (resync)', async () => {
    latest().open()
    latest().drop()
    expect(statuses.at(-1)).toBe('reconnecting')
    expect(FakeWebSocket.instances).toHaveLength(1)

    await vi.advanceTimersByTimeAsync(1000)
    expect(FakeWebSocket.instances).toHaveLength(2)
    latest().open()
    expect(events).toEqual(['resync'])
    expect(statuses.at(-1)).toBe('live')
  })

  it('waits longer after each failed attempt, checking the session each time', async () => {
    latest().drop() // refused before it opened
    await vi.advanceTimersByTimeAsync(1999)
    expect(FakeWebSocket.instances).toHaveLength(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(FakeWebSocket.instances).toHaveLength(2)

    latest().drop()
    await vi.advanceTimersByTimeAsync(4999)
    expect(FakeWebSocket.instances).toHaveLength(2)
    await vi.advanceTimersByTimeAsync(1)
    expect(FakeWebSocket.instances).toHaveLength(3)
    expect(checkSession).toHaveBeenCalledTimes(2)
  })

  it('stops for good when the session has ended', async () => {
    checkSession.mockResolvedValue(false)
    latest().open()
    latest().drop(SESSION_ENDED_CLOSE_CODE)
    await vi.advanceTimersByTimeAsync(60_000)
    expect(checkSession).toHaveBeenCalledTimes(1)
    expect(FakeWebSocket.instances).toHaveLength(1)
  })

  it('reconnects after a session-ended close when still signed in (e.g. own password change)', async () => {
    latest().open()
    latest().drop(SESSION_ENDED_CLOSE_CODE)
    await vi.advanceTimersByTimeAsync(1000)
    expect(checkSession).toHaveBeenCalledTimes(1)
    expect(FakeWebSocket.instances).toHaveLength(2)
  })

  it('replaces a connection that went silent (no ping for 60 s)', async () => {
    const first = latest()
    first.open()
    await vi.advanceTimersByTimeAsync(59_999)
    expect(first.closedWith).toBeNull()
    await vi.advanceTimersByTimeAsync(1)
    expect(first.closedWith).toBe(1000)
    expect(statuses.at(-1)).toBe('reconnecting')
    await vi.advanceTimersByTimeAsync(1000)
    expect(FakeWebSocket.instances).toHaveLength(2)
  })

  it('closes and stays closed after stop()', async () => {
    latest().open()
    connection.stop()
    expect(FakeWebSocket.instances[0].closedWith).toBe(1000)
    await vi.advanceTimersByTimeAsync(60_000)
    expect(FakeWebSocket.instances).toHaveLength(1)
  })
})

describe('live connection in the Android app (an address that needs a request first)', () => {
  let statuses
  let checkSession
  let connection
  let tickets

  beforeEach(() => {
    vi.useFakeTimers()
    vi.spyOn(Math, 'random').mockReturnValue(0.5)
    FakeWebSocket.instances = []
    vi.stubGlobal('WebSocket', FakeWebSocket)
    vi.stubGlobal('window', { location: { protocol: 'https:', host: 'localhost' }, addEventListener: vi.fn(), removeEventListener: vi.fn() })
    statuses = []
    tickets = 0
    checkSession = vi.fn().mockResolvedValue(true)
  })

  afterEach(() => {
    connection?.stop()
    useLiveAddress(null)
    vi.useRealTimers()
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  function start(getAddress) {
    useLiveAddress(getAddress)
    connection = createLiveConnection({ onEvent: () => {}, onStatus: (status) => statuses.push(status), checkSession })
    connection.start()
  }

  it('connects to the address it was given, with a new ticket each time', async () => {
    start(async () => `ws://10.0.2.2:8080/api/live?ticket=t${++tickets}`)
    await vi.advanceTimersByTimeAsync(0)
    expect(latest().url).toBe('ws://10.0.2.2:8080/api/live?ticket=t1')
    latest().open()
    latest().drop()
    await vi.advanceTimersByTimeAsync(1_000)
    expect(latest().url).toBe('ws://10.0.2.2:8080/api/live?ticket=t2')
  })

  it('no ticket (offline, signed out) counts as a refused connection: the session is checked, then it retries', async () => {
    let fail = true
    start(async () => {
      if (fail) throw new Error('offline')
      return 'ws://10.0.2.2:8080/api/live?ticket=ok'
    })
    await vi.advanceTimersByTimeAsync(0)
    expect(FakeWebSocket.instances).toHaveLength(0)
    expect(checkSession).toHaveBeenCalledOnce()
    expect(statuses).toEqual(['connecting', 'reconnecting'])
    fail = false
    await vi.advanceTimersByTimeAsync(2_000)
    expect(latest().url).toBe('ws://10.0.2.2:8080/api/live?ticket=ok')
  })

  it('stops for good when the session ended, and a ticket arriving after stop() opens nothing', async () => {
    checkSession.mockResolvedValue(false)
    start(async () => {
      throw new Error('401')
    })
    await vi.advanceTimersByTimeAsync(60_000)
    expect(checkSession).toHaveBeenCalledOnce()
    expect(FakeWebSocket.instances).toHaveLength(0)

    let release
    start(() => new Promise((resolve) => (release = resolve)))
    connection.stop()
    release('ws://late')
    await vi.advanceTimersByTimeAsync(0)
    expect(FakeWebSocket.instances).toHaveLength(0)
  })
})
