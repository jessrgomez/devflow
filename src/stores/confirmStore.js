/*
 * The app's confirmation dialog (ConfirmDialog, shown by AppLayout), used
 * instead of the browser's window.confirm:
 *
 *   const ok = await useConfirmStore().ask({
 *     title: 'Deactivate Hana Kim?',
 *     message: 'They’ll be signed out right away...',
 *     confirmLabel: 'Deactivate',
 *     tone: 'danger',            // 'danger' for destructive actions, else 'primary'
 *   })
 *
 * Resolves true when confirmed, false when cancelled (Cancel, Escape, the
 * backdrop, or a newer question replacing this one).
 */
import { defineStore } from 'pinia'
import { shallowRef } from 'vue'

export const useConfirmStore = defineStore('confirm', () => {
  /** The question on screen: { title, message, confirmLabel, cancelLabel, tone }, or null. */
  const request = shallowRef(null)
  let resolveCurrent = null

  function ask({ title, message = '', confirmLabel = 'Confirm', cancelLabel = 'Cancel', tone = 'primary' }) {
    resolveCurrent?.(false)
    request.value = { title, message, confirmLabel, cancelLabel, tone }
    return new Promise((resolve) => {
      resolveCurrent = resolve
    })
  }

  function answer(confirmed) {
    resolveCurrent?.(confirmed)
    resolveCurrent = null
    request.value = null
  }

  return { request, ask, answer }
})
