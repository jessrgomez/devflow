<script setup>
/*
 * Android app: how DevFlow is connected (Step 9), in the top bar: Offline, Server unavailable,
 * Checking connection, Sign in required. Hidden in a browser and while online (the live-updates
 * pill next to it says "Live" then). Tapping it while offline asks the server again (Reconnect).
 * Icon and text, never color alone; nothing about the server beyond "can't reach it".
 */
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import { isNativeApp } from '@/platform/platform.js'
import { CONNECTION, useAuthStore } from '@/stores/authStore.js'

const auth = useAuthStore()
const enabled = isNativeApp()

const STATES = {
  [CONNECTION.OFFLINE]: {
    label: 'Offline',
    icon: 'wifi-off',
    hint: 'You are working offline. Supported changes are saved on this device.',
    reconnect: true,
  },
  [CONNECTION.BACKEND_UNAVAILABLE]: {
    label: 'Server unavailable',
    icon: 'alert',
    hint: 'Your device is connected, but DevFlow cannot reach the server.',
    reconnect: true,
  },
  [CONNECTION.CHECKING]: { label: 'Checking…', icon: 'refresh', hint: 'Checking DevFlow connection...', reconnect: false },
  [CONNECTION.AUTHENTICATION_REQUIRED]: {
    label: 'Sign in required',
    icon: 'lock',
    hint: 'Reconnect and sign in to continue.',
    reconnect: false,
  },
}

const state = computed(() => (enabled ? (STATES[auth.connection] ?? null) : null))

function reconnect() {
  if (state.value?.reconnect && !auth.revalidating) auth.revalidate()
}
</script>

<template>
  <button
    v-if="state"
    type="button"
    class="connection-status"
    :class="`connection-status--${auth.connection}`"
    :title="state.hint"
    :aria-label="`${state.label}. ${state.hint}${state.reconnect ? ' Tap to reconnect.' : ''}`"
    :aria-disabled="!state.reconnect"
    @click="reconnect"
  >
    <AppIcon
      :name="state.icon"
      :size="14"
      :class="{ 'connection-status__spin': auth.connection === CONNECTION.CHECKING }"
    />
    <span class="connection-status__label">{{ state.label }}</span>
  </button>
</template>

<style scoped>
.connection-status {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 40px; /* a finger-sized target on phones */
  padding: 0 var(--space-3);
  border: 0;
  border-radius: var(--radius-full);
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
  font: inherit;
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
  white-space: nowrap;
  cursor: pointer;
}

.connection-status[aria-disabled='true'] {
  cursor: default;
}

.connection-status--backend_unavailable,
.connection-status--authentication_required {
  background: var(--tone-red-bg);
  color: var(--tone-red-fg);
}

.connection-status--checking {
  background: var(--tone-blue-bg);
  color: var(--tone-blue-fg);
}

.connection-status__spin {
  animation: connection-status-spin 1s linear infinite;
}

@keyframes connection-status-spin {
  to {
    transform: rotate(360deg);
  }
}

@media (prefers-reduced-motion: reduce) {
  .connection-status__spin {
    animation: none;
  }
}

/* Phones: the icon only (the label is in aria-label). */
@media (max-width: 599px) {
  .connection-status__label {
    display: none;
  }
}
</style>
