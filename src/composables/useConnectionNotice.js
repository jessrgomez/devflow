/*
 * Android app: "Back online" for a moment (Step 9 UX, approved 2026-12-11) once DevFlow reaches its
 * server again after being offline or unable to reach it. Worked out from the auth store's own
 * connection state: no listener, timer or request of its own beyond the few seconds it shows.
 * Never on start-up (checking, then online), never in a browser, never after signing in again.
 */
import { getCurrentScope, onScopeDispose, ref, watch } from 'vue'
import { CONNECTION } from '@/stores/authStore.js'

/** How long "Back online" shows. */
export const RESTORED_MS = 4000

/** The states that mean DevFlow wasn't connected (offline mode). */
const DISCONNECTED = new Set([CONNECTION.OFFLINE, CONNECTION.BACKEND_UNAVAILABLE])

/**
 * @param auth  the auth store (its `connection`)
 * @returns {{ restored: import('vue').Ref<boolean> }} true for RESTORED_MS after reconnecting
 */
export function useConnectionNotice(auth, { enabled = true, durationMs = RESTORED_MS } = {}) {
  const restored = ref(false)
  if (!enabled) return { restored }
  let wasDisconnected = DISCONNECTED.has(auth.connection)
  let timer = null

  function hide() {
    clearTimeout(timer)
    timer = null
    restored.value = false
  }

  watch(
    () => auth.connection,
    (connection) => {
      if (DISCONNECTED.has(connection)) {
        wasDisconnected = true
        hide()
      } else if (connection === CONNECTION.ONLINE && wasDisconnected) {
        wasDisconnected = false
        hide()
        restored.value = true
        timer = setTimeout(hide, durationMs)
      } else if (connection === CONNECTION.AUTHENTICATION_REQUIRED) {
        // Signed out (or the session ended): signing in again isn't "back online".
        wasDisconnected = false
        hide()
      } else if (connection !== CONNECTION.CHECKING) {
        hide()
      }
    },
  )

  if (getCurrentScope()) onScopeDispose(hide)
  return { restored }
}
