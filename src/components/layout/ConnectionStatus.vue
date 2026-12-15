<script setup>
/*
 * Android app: how DevFlow is connected (Step 9), in the top bar: Offline, Server unavailable,
 * Checking connection, Sign in required, and "Back online" for a few seconds after reconnecting
 * (useConnectionNotice). Hidden in a browser and otherwise while online (the live-updates pill next
 * to it says "Live" then). Tapping it while offline asks the server again (Reconnect). Icon and
 * text, never color alone; nothing about the server beyond "can't reach it". A status region that's
 * always there announces "Back online" to screen readers.
 */
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import { useConnectionNotice } from '@/composables/useConnectionNotice.js'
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

const RESTORED = { label: 'Back online', icon: 'check-circle', hint: 'DevFlow is connected to the server again.', reconnect: false }
const { restored } = useConnectionNotice(auth, { enabled })

const state = computed(() => {
  if (!enabled) return null
  return STATES[auth.connection] ?? (restored.value ? RESTORED : null)
})
const announcement = computed(() => (restored.value ? `${RESTORED.label}. ${RESTORED.hint}` : ''))

/** Offline mode has its own recheck; online mode (no offline access) asks for the session again. */
function reconnect() {
  if (!state.value?.reconnect || auth.revalidating) return
  if (auth.isOffline) auth.revalidate()
  else auth.ensureSessionChecked({ maxAgeMs: 0 })
}
/** Not in offline mode (no offline access on this phone): nothing is saved here, so don't say it is. */
const hint = computed(() =>
  state.value && auth.connection === CONNECTION.OFFLINE && !auth.isOffline
    ? 'You are offline. Connect to the internet to keep working.'
    : (state.value?.hint ?? ''),
)
</script>

<template>
  <span v-if="enabled" class="visually-hidden" role="status" aria-live="polite">{{ announcement }}</span>
  <button
    v-if="state"
    type="button"
    class="connection-status"
    :class="state === RESTORED ? 'connection-status--restored' : `connection-status--${auth.connection}`"
    :title="hint"
    :aria-label="`${state.label}. ${hint}${state.reconnect ? ' Tap to reconnect.' : ''}`"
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

.connection-status--restored {
  background: var(--tone-teal-bg);
  color: var(--tone-teal-fg);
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

/* Phones: the icon only (the label is in aria-label); "Back online" is short and brief, so it's said. */
@media (max-width: 599px) {
  .connection-status__label {
    display: none;
  }

  .connection-status--restored .connection-status__label {
    display: inline;
  }
}
</style>
