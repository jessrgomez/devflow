/*
 * This tab's live-updates connection (liveService.js), shared by everything
 * that shows data. AppLayout starts it for signed-in pages; components listen
 * with useLiveEvents(), stores with subscribe().
 *
 *   status: 'off' | 'connecting' | 'live' | 'reconnecting'   (shown in the top bar)
 */
import { defineStore } from 'pinia'
import { ref } from 'vue'
import { createLiveConnection } from '@/services/liveService.js'
import { useAuthStore } from './authStore.js'

export const useLiveStore = defineStore('live', () => {
  const auth = useAuthStore()
  const status = ref('off')
  const listeners = new Set()
  let connection = null
  let sessionEndedHandler = null

  /** Calls `listener(event)` for every update; returns the function that stops it. */
  function subscribe(listener) {
    listeners.add(listener)
    return () => listeners.delete(listener)
  }

  function dispatch(event) {
    // An admin changed this person's role: read the new permissions.
    if (event.type === 'session.changed') auth.refreshSession().catch(() => {})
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
    if (connection) return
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

  return { status, subscribe, start, stop, onSessionEnded }
})
