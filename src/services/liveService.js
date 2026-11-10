/*
 * Live updates: one WebSocket per tab to /api/live (same origin; the Vite dev
 * server passes it to the API). The API pushes a JSON frame for every saved
 * change, { type, projectId?, data? }, where data has the same shape the REST
 * endpoints return (event types: backend live/LiveUpdates.java). Changes are
 * always made through the REST API; this connection only listens.
 *
 * - It reconnects by itself, waiting a little longer each time (1 s up to
 *   30 s), and right away when the browser comes back online.
 * - The API pings every 25 s, so 60 s without any frame means the connection
 *   silently died: it is dropped and replaced.
 * - Missed events are not replayed. After a reconnect, listeners get
 *   { type: 'resync' } and reload what they show.
 * - Close code 4401 means the session ended (or was renewed). A connection
 *   refused before it opened can mean the same. Either way checkSession()
 *   decides whether to reconnect or stop.
 * - The Android app connects to the API's address with a one-time ticket
 *   instead of the cookie (useLiveAddress, set by platform/deviceSession.js).
 */

export const SESSION_ENDED_CLOSE_CODE = 4401
const LIVE_PATH = '/api/live'
const RETRY_DELAYS_MS = [1_000, 2_000, 5_000, 10_000, 30_000]
const SILENCE_LIMIT_MS = 60_000

function sameOriginAddress() {
  const scheme = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
  return `${scheme}//${window.location.host}${LIVE_PATH}`
}

/**
 * Where each new connection goes: an address, or a promise of one. Browsers connect right away; the
 * Android app asks the API for a one-time ticket first (deviceSession.js).
 */
let liveAddress = sameOriginAddress

/** Android app only: how to get the address of each new connection (may return a promise). */
export function useLiveAddress(getAddress) {
  liveAddress = getAddress ?? sameOriginAddress
}

/** The next retry delay, spread by ±20% so tabs don't all reconnect at the same moment. */
function retryDelay(attempt) {
  const base = RETRY_DELAYS_MS[Math.min(attempt, RETRY_DELAYS_MS.length - 1)]
  return Math.round(base * (0.8 + Math.random() * 0.4))
}

/**
 * @param {Object} handlers
 * @param {(event: Object) => void} handlers.onEvent
 * @param {(status: 'connecting' | 'live' | 'reconnecting') => void} handlers.onStatus
 * @param {() => Promise<boolean>} handlers.checkSession  Resolves false when the session has ended.
 * @returns {{ start: () => void, stop: () => void }}
 */
export function createLiveConnection({ onEvent, onStatus, checkSession }) {
  let socket = null
  let stopped = true
  let failedAttempts = 0
  let hasBeenLive = false // after the first connection, every new one may have missed events
  let retryTimer = null
  let silenceTimer = null
  let attempt = 0 // which connect() is the latest: an older one still getting its address gives up

  function connect() {
    clearTimeout(retryTimer)
    onStatus(hasBeenLive || failedAttempts > 0 ? 'reconnecting' : 'connecting')
    const thisAttempt = ++attempt

    let address
    try {
      address = liveAddress()
    } catch {
      address = null
    }
    if (typeof address?.then !== 'function') {
      open(address)
      return
    }
    address
      .catch(() => null)
      .then((value) => {
        if (!stopped && thisAttempt === attempt) open(value)
      })
  }

  function open(address) {
    if (!address) {
      // No address (the app got no ticket: offline, or signed out): like a connection refused.
      retryAfterClose(false)
      return
    }
    const current = new WebSocket(address)
    socket = current
    let opened = false

    current.onopen = () => {
      opened = true
      failedAttempts = 0
      onStatus('live')
      expectFrameSoon(current)
      if (hasBeenLive) onEvent({ type: 'resync' })
      hasBeenLive = true
    }

    current.onmessage = (message) => {
      expectFrameSoon(current)
      let event
      try {
        event = JSON.parse(message.data)
      } catch {
        return // not ours; ignore
      }
      if (event?.type && event.type !== 'ping') onEvent(event)
    }

    current.onclose = async (closeEvent) => {
      if (socket !== current) return // replaced or stopped
      socket = null
      clearTimeout(silenceTimer)
      if (stopped) return
      await retryAfterClose(opened, closeEvent.code)
    }
  }

  async function retryAfterClose(opened, code) {
    onStatus('reconnecting')
    if (!opened) failedAttempts += 1

    if (code === SESSION_ENDED_CLOSE_CODE || !opened) {
      const stillSignedIn = await checkSession()
      if (stopped) return
      if (!stillSignedIn) {
        stop()
        return
      }
    }
    retryTimer = setTimeout(connect, retryDelay(failedAttempts))
  }

  /** A connection that stays silent past the ping interval is dead: replace it. */
  function expectFrameSoon(current) {
    clearTimeout(silenceTimer)
    silenceTimer = setTimeout(() => {
      if (socket !== current) return
      socket = null
      current.onclose = null
      current.close()
      onStatus('reconnecting')
      retryTimer = setTimeout(connect, retryDelay(0))
    }, SILENCE_LIMIT_MS)
  }

  function reconnectNow() {
    if (stopped || socket) return
    failedAttempts = 0
    connect()
  }

  function start() {
    if (!stopped) return
    stopped = false
    window.addEventListener('online', reconnectNow)
    connect()
  }

  function stop() {
    stopped = true
    clearTimeout(retryTimer)
    clearTimeout(silenceTimer)
    window.removeEventListener('online', reconnectNow)
    const current = socket
    socket = null
    current?.close(1000)
  }

  return { start, stop }
}
