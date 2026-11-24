/*
 * This tab's live-updates connection (liveService.js), shared by everything
 * that shows data. AppLayout starts it for signed-in pages; components listen
 * with useLiveEvents(), stores with subscribe().
 *
 *   status: 'off' | 'connecting' | 'live' | 'reconnecting'   (shown in the top bar)
 */
import { defineStore } from 'pinia'
import { ref } from 'vue'
import { IS_DEMO } from '@/demo/demoMode.js'
import { createLiveConnection } from '@/services/liveService.js'
import { useAuthStore } from './authStore.js'

export const useLiveStore = defineStore('live', () => {
  const auth = useAuthStore()
  const status = ref('off')
  const listeners = new Set()
  let connection = null
  let sessionEndedHandler = null
  /** The session re-read after the last session.changed / permissions.changed (see sessionRefreshed). */
  let sessionRefresh = Promise.resolve()

  /** Calls `listener(event)` for every update; returns the function that stops it. */
  function subscribe(listener) {
    listeners.add(listener)
    return () => listeners.delete(listener)
  }

  function dispatch(event) {
    // An admin changed this person's role, or what roles give: read the new permissions.
    if (event.type === 'session.changed' || event.type === 'permissions.changed') {
      sessionRefresh = auth.refreshSession().catch(() => {})
    }
    for (const listener of [...listeners]) {
      try {
        listener(event)
      } catch (err) {
        console.error(`Live update "${event.type}" couldn't be applied`, err) // one view's bug mustn't stop the others
      }
    }
  }

  /** Still signed in? If not, the session-ended handler shows the sign-in page. */
  async function checkSession() {
    await auth.ensureSessionChecked({ maxAgeMs: 0 })
    if (auth.isSignedIn) return true
    sessionEndedHandler?.()
    return false
  }

  function start() {
    // DevFlow Demo: no server to listen to, so no connection (and no "Live" in the top bar).
    if (IS_DEMO || connection) return
    connection = createLiveConnection({
      onEvent: dispatch,
      onStatus: (value) => {
        status.value = value
      },
      checkSession,
    })
    connection.start()
  }

  function stop() {
    connection?.stop()
    connection = null
    status.value = 'off'
  }

  /** What to do when the connection finds the session has ended (main.js shows the sign-in page). */
  function onSessionEnded(handler) {
    sessionEndedHandler = handler
  }

  /**
   * Every page reloads what it shows, as after a reconnect (e.g. once access changed, so data the
   * person may no longer see doesn't stay on screen).
   */
  function resync() {
    dispatch({ type: 'resync' })
  }

  /** Resolves once the session (your workspace permissions) re-read for the latest change has arrived. */
  function sessionRefreshed() {
    return sessionRefresh
  }

  return { status, subscribe, start, stop, onSessionEnded, resync, sessionRefreshed }
})
