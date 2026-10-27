<script setup>
/*
 * Modal dialog built on the native <dialog> element. The browser handles
 * the hard parts: focus stays inside, the page behind is inert, and Escape
 * closes it. Focus returns to the element that opened it.
 *
 *   variant="modal"  centered (full screen on phones)
 *   variant="sheet"  full-height panel on the right, used for task details
 */
import { onMounted, ref, useId, watch } from 'vue'
import AppIcon from './AppIcon.vue'

const props = defineProps({
  open: { type: Boolean, default: false },
  title: { type: String, required: true },
  variant: { type: String, default: 'modal' },
  /** md | lg (modal width) */
  size: { type: String, default: 'md' },
  /** Return false to keep the dialog open, e.g. to protect unsaved changes. */
  beforeClose: { type: Function, default: null },
})

const emit = defineEmits(['close'])

const dialogRef = ref(null)
const titleId = useId()
let pointerStartedOnBackdrop = false

function syncOpenState() {
  const dialog = dialogRef.value
  if (!dialog) return
  if (props.open && !dialog.open) dialog.showModal()
  if (!props.open && dialog.open) dialog.close()
}

onMounted(syncOpenState)
watch(() => props.open, syncOpenState, { flush: 'post' })

function requestClose() {
  if (props.beforeClose && props.beforeClose() === false) return
  emit('close')
}

// Escape key: let us decide (unsaved changes) instead of closing right away.
function handleCancel(event) {
  event.preventDefault()
  requestClose()
}

// Clicking the dimmed backdrop closes the dialog. Checking where the press
// started avoids closing when someone drags a text selection out of a field.
function handlePointerDown(event) {
  pointerStartedOnBackdrop = event.target === dialogRef.value
}

function handleClick(event) {
  if (pointerStartedOnBackdrop && event.target === dialogRef.value) requestClose()
  pointerStartedOnBackdrop = false
}

// The browser can still close the dialog itself (e.g. a second Escape in Chrome).
function handleNativeClose() {
  if (props.open) emit('close')
}
</script>

<template>
  <dialog
    ref="dialogRef"
    class="dialog"
    :class="[`dialog--${variant}`, `dialog--${size}`]"
    :aria-labelledby="titleId"
    @cancel="handleCancel"
    @close="handleNativeClose"
    @pointerdown="handlePointerDown"
    @click="handleClick"
  >
    <div class="dialog__surface">
      <header class="dialog__header">
        <div class="dialog__heading">
          <slot name="eyebrow" />
          <h2 :id="titleId" class="dialog__title">{{ title }}</h2>
        </div>
        <button type="button" class="icon-btn dialog__close" aria-label="Close" @click="requestClose">
          <AppIcon name="close" />
        </button>
      </header>

      <div class="dialog__body">
        <slot />
      </div>

      <footer v-if="$slots.footer" class="dialog__footer">
        <slot name="footer" />
      </footer>
    </div>
  </dialog>
</template>

<style scoped>
.dialog {
  max-width: none;
  max-height: none;
  padding: 0;
  overflow: visible;
  border: 0;
  background: transparent;
  color: inherit;
}

.dialog::backdrop {
  background: rgba(10, 23, 41, 0.55);
}

.dialog__surface {
  display: flex;
  flex-direction: column;
  max-height: calc(100dvh - 48px);
  overflow: hidden;
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-lg);
}

.dialog__header {
  display: flex;
  flex-shrink: 0;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-4) var(--space-4) var(--space-4) var(--space-6);
  border-bottom: 1px solid var(--color-border);
}

.dialog__heading {
  min-width: 0;
  padding-top: var(--space-1);
}

.dialog__title {
  color: var(--color-text);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
  overflow-wrap: anywhere;
}

.dialog__close {
  flex-shrink: 0;
}

.dialog__body {
  flex: 1;
  overflow-y: auto;
  padding: var(--space-5) var(--space-6);
  overscroll-behavior: contain;
}

.dialog__footer {
  display: flex;
  flex-shrink: 0;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-6);
  border-top: 1px solid var(--color-border);
  background: var(--color-bg-subtle);
}

/* ---------- Centered modal ---------- */
.dialog--modal {
  width: min(560px, calc(100vw - 32px));
  margin: auto;
}

.dialog--modal.dialog--lg {
  width: min(720px, calc(100vw - 32px));
}

/* ---------- Side sheet ---------- */
.dialog--sheet {
  width: min(520px, 100vw);
  height: 100dvh;
  margin: 0 0 0 auto;
}

.dialog--sheet .dialog__surface {
  height: 100%;
  max-height: none;
  border-radius: 0;
}

.dialog--sheet[open] .dialog__surface {
  animation: sheet-in var(--duration-base) var(--ease-out);
}

@keyframes sheet-in {
  from {
    transform: translateX(24px);
    opacity: 0;
  }
}

/* ---------- Phones: dialogs take the whole screen ---------- */
@media (max-width: 559px) {
  .dialog--modal,
  .dialog--modal.dialog--lg {
    width: 100vw;
    height: 100dvh;
    margin: 0;
  }

  .dialog--modal .dialog__surface {
    height: 100%;
    max-height: none;
    border-radius: 0;
  }

  .dialog__header {
    padding-left: var(--space-4);
  }

  .dialog__body {
    padding: var(--space-4);
  }

  .dialog__footer {
    padding: var(--space-3) var(--space-4);
  }
}
</style>
