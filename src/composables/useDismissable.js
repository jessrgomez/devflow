import { onBeforeUnmount, watch } from 'vue'

/**
 * Closes a dropdown/menu when the user clicks outside it or presses Escape.
 * Listeners are only attached while the menu is open.
 *
 * @param {import('vue').Ref<HTMLElement|null>} containerRef  Wraps both the trigger and the panel.
 * @param {import('vue').Ref<boolean>} isOpen
 * @param {Object} [options]
 * @param {import('vue').Ref<HTMLElement|null>} [options.returnFocusTo]  Focused after closing with Escape.
 */
export function useDismissable(containerRef, isOpen, { returnFocusTo } = {}) {
  function handlePointerDown(event) {
    if (containerRef.value && !containerRef.value.contains(event.target)) {
      isOpen.value = false
    }
  }

  function handleKeydown(event) {
    if (event.key === 'Escape') {
      isOpen.value = false
      returnFocusTo?.value?.focus()
    }
  }

  function addListeners() {
    document.addEventListener('pointerdown', handlePointerDown)
    document.addEventListener('keydown', handleKeydown)
  }

  function removeListeners() {
    document.removeEventListener('pointerdown', handlePointerDown)
    document.removeEventListener('keydown', handleKeydown)
  }

  watch(isOpen, (open) => (open ? addListeners() : removeListeners()))
  onBeforeUnmount(removeListeners)
}
