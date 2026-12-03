<script setup>
/* Renders toasts from the toast store. The live region announces them to screen readers. */
import AppIcon from './AppIcon.vue'
import { useToastStore } from '@/stores/toastStore.js'

const toastStore = useToastStore()

const ICONS = { success: 'check-circle', error: 'alert', info: 'flag' }
</script>

<template>
  <div class="toast-region" aria-live="polite">
    <TransitionGroup name="toast">
      <div v-for="toast in toastStore.toasts" :key="toast.id" class="toast" :class="`toast--${toast.tone}`">
        <AppIcon :name="ICONS[toast.tone] ?? 'flag'" :size="18" class="toast__icon" />
        <p class="toast__message">{{ toast.message }}</p>
        <a
          v-if="toast.action && toast.action.href.startsWith('https://')"
          :href="toast.action.href"
          target="_blank"
          rel="noopener noreferrer"
          class="toast__action"
          @click="toastStore.dismiss(toast.id)"
        >
          {{ toast.action.label }}
        </a>
        <button
          type="button"
          class="toast__dismiss"
          aria-label="Dismiss message"
          @click="toastStore.dismiss(toast.id)"
        >
          <AppIcon name="close" :size="14" />
        </button>
      </div>
    </TransitionGroup>
  </div>
</template>

<style scoped>
.toast-region {
  position: fixed;
  right: var(--space-4);
  bottom: var(--space-4);
  z-index: calc(var(--z-drawer) + 10);
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  width: min(380px, calc(100vw - 32px));
  pointer-events: none;
}

.toast {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-3) var(--space-3) var(--space-4);
  border-radius: var(--radius-md);
  background: var(--color-brand-navy);
  box-shadow: var(--shadow-lg);
  color: #fff;
  pointer-events: auto;
}

.toast__icon {
  margin-top: 1px;
}

.toast--success .toast__icon {
  color: var(--color-brand-teal);
}

.toast--error {
  background: var(--tone-red-fg);
}

.toast--info .toast__icon {
  color: #7cc4f2;
}

.toast__message {
  flex: 1;
  font-size: var(--text-sm);
  line-height: 1.45;
}

.toast__dismiss {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: rgba(255, 255, 255, 0.8);
}

.toast__action {
  flex-shrink: 0;
  align-self: center;
  padding: 2px var(--space-3);
  border-radius: var(--radius-sm);
  background: #fff;
  color: var(--color-brand-navy);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
  text-decoration: none;
}

.toast__action:hover {
  background: rgba(255, 255, 255, 0.88);
}

.toast__action:focus-visible {
  outline-color: #fff;
}

.toast__dismiss:hover {
  background: rgba(255, 255, 255, 0.12);
  color: #fff;
}

.toast__dismiss:focus-visible {
  outline-color: #fff;
}

.toast-enter-active,
.toast-leave-active {
  transition:
    opacity var(--duration-base) ease,
    transform var(--duration-base) var(--ease-out);
}

.toast-enter-from,
.toast-leave-to {
  opacity: 0;
  transform: translateY(8px);
}

@media (max-width: 479px) {
  .toast-region {
    right: var(--space-4);
    left: var(--space-4);
    width: auto;
  }
}
</style>
