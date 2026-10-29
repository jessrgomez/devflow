import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { SESSION_ENDED_CLOSE_CODE, createLiveConnection } from './liveService.js'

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
