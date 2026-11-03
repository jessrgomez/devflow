/*
 * "Discard your changes?" for forms in a dialog, asked in the app's own confirmation modal
 * (ConfirmDialog) instead of the browser's window.confirm:
 *
 *   const confirmDiscard = useDiscardConfirm()
 *   async function confirmClose() {
 *     return !isDirty.value || (await confirmDiscard('Discard your changes to this task?'))
 *   }
 *
 * Resolves true to discard (close the form), false to keep editing.
 */
import { useConfirmStore } from '@/stores/confirmStore.js'

export function useDiscardConfirm() {
  const confirm = useConfirmStore()
  return (title) =>
    confirm.ask({
      title,
      message: 'What you entered here hasn’t been saved.',
      confirmLabel: 'Discard',
      cancelLabel: 'Keep editing',
      tone: 'danger',
    })
}
