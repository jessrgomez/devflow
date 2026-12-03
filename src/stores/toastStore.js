/*
 * Short confirmation messages ("Task WEB-153 created") shown in the corner.
 * Any component can call toast.success() / toast.error(); AppLayout renders them.
 * The same message shown again while it's still up isn't stacked: it stays once, for its
 * full time again (e.g. "Reconnect" tapped several times while offline).
 * A toast can offer one link as a button (`action: { label, href }`, e.g. "Join" for a call): it
 * opens in a new tab (the call's app on Android) and stays up longer.
 */
import { defineStore } from 'pinia'
import { ref } from 'vue'

const DEFAULT_TIMEOUT_MS = 5000
const ERROR_TIMEOUT_MS = 8000
const ACTION_TIMEOUT_MS = 20000

export const useToastStore = defineStore('toasts', () => {
  const toasts = ref([])
  const timers = new Map()
  let nextId = 1

  function dismiss(id) {
    clearTimeout(timers.get(id))
    timers.delete(id)
    toasts.value = toasts.value.filter((toast) => toast.id !== id)
  }

  function startTimer(id, timeout) {
    clearTimeout(timers.get(id))
    if (timeout) timers.set(id, setTimeout(() => dismiss(id), timeout))
  }

  function show(message, { tone = 'info', timeout, action = null } = {}) {
    timeout ??= action ? ACTION_TIMEOUT_MS : DEFAULT_TIMEOUT_MS
    const shown = toasts.value.find((toast) => toast.message === message && toast.tone === tone)
    if (shown) {
      startTimer(shown.id, timeout)
      return shown.id
    }
    const id = nextId++
    toasts.value = [...toasts.value, { id, message, tone, action }]
    startTimer(id, timeout)
    return id
  }

  return {
    toasts,
    dismiss,
    show,
    success: (message) => show(message, { tone: 'success' }),
    error: (message) => show(message, { tone: 'error', timeout: ERROR_TIMEOUT_MS }),
    info: (message) => show(message, { tone: 'info' }),
  }
})
