/*
 * Short confirmation messages ("Task WEB-153 created") shown in the corner.
 * Any component can call toast.success() / toast.error(); AppLayout renders them.
 */
import { defineStore } from 'pinia'
import { ref } from 'vue'

const DEFAULT_TIMEOUT_MS = 5000
const ERROR_TIMEOUT_MS = 8000

export const useToastStore = defineStore('toasts', () => {
  const toasts = ref([])
  let nextId = 1

  function dismiss(id) {
    toasts.value = toasts.value.filter((toast) => toast.id !== id)
  }

  function show(message, { tone = 'info', timeout = DEFAULT_TIMEOUT_MS } = {}) {
    const id = nextId++
    toasts.value = [...toasts.value, { id, message, tone }]
    if (timeout) setTimeout(() => dismiss(id), timeout)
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
