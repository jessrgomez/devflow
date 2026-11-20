<script setup>
/*
 * Android app: the top bar's sync indicator (Step 8). Shows whether changes saved on this phone
 * are waiting, being sent, or need attention, and opens the Sync panel. Hidden in a browser and
 * when there is nothing to say.
 */
import { computed, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import { useSyncStore } from '@/stores/syncStore.js'
import SyncPanel from './SyncPanel.vue'

const sync = useSyncStore()
const panelOpen = ref(false)

const count = computed(() => sync.pendingCount)
const STATES = {
  offline: { label: 'Offline', icon: 'wifi-off', tone: 'amber', hint: 'You have changes saved on this device that have not been synchronized.' },
  syncing: { label: 'Syncing…', icon: 'refresh', tone: 'blue', hint: 'DevFlow is securely sending your pending changes to the server.' },
  conflict: { label: 'Conflict', icon: 'alert', tone: 'red', hint: 'A record was modified on the server. Review the differences before continuing.' },
  access: { label: 'Authorization required', icon: 'lock', tone: 'red', hint: 'Your permissions have changed. Some offline operations cannot be synchronized.' },
  failed: { label: 'Sync failed', icon: 'x-circle', tone: 'red', hint: 'Some changes couldn’t be sent. Open to see why.' },
  pending: { label: 'Pending changes', icon: 'clock', tone: 'amber', hint: 'You have changes saved on this device that have not been synchronized.' },
  synced: { label: 'Synced', icon: 'check-circle', tone: 'teal', hint: 'All eligible pending changes have been synchronized successfully.' },
}
const state = computed(() => STATES[sync.indicator] ?? null)
</script>

<template>
  <template v-if="sync.enabled">
    <button
      v-if="state"
      type="button"
      class="sync-status"
      :class="`sync-status--${state.tone}`"
      :title="state.hint"
      :aria-label="`${state.label}${count ? `, ${count} ${count === 1 ? 'change' : 'changes'} on this phone` : ''}. ${state.hint}`"
      @click="panelOpen = true"
    >
      <AppIcon :name="state.icon" :size="14" :class="{ 'sync-status__spin': sync.indicator === 'syncing' }" />
      <span class="sync-status__label">{{ state.label }}</span>
      <span v-if="count" class="sync-status__count" aria-hidden="true">{{ count }}</span>
    </button>
    <SyncPanel :open="panelOpen" @close="panelOpen = false" />
  </template>
</template>

<style scoped>
.sync-status {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 40px; /* a finger-sized target on phones */
  padding: 0 var(--space-3);
  border: 0;
  border-radius: var(--radius-full);
  font: inherit;
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
  white-space: nowrap;
  cursor: pointer;
}

.sync-status--amber {
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}

.sync-status--blue {
  background: var(--tone-blue-bg);
  color: var(--tone-blue-fg);
}

.sync-status--red {
  background: var(--tone-red-bg);
  color: var(--tone-red-fg);
}

.sync-status--teal {
  background: var(--tone-teal-bg);
  color: var(--tone-teal-fg);
}

.sync-status__count {
  min-width: 18px;
  padding: 0 5px;
  border-radius: var(--radius-full);
  background: color-mix(in srgb, currentColor 18%, transparent);
  text-align: center;
  line-height: 18px;
}

.sync-status__spin {
  animation: sync-status-spin 1s linear infinite;
}

@keyframes sync-status-spin {
  to {
    transform: rotate(360deg);
  }
}

@media (prefers-reduced-motion: reduce) {
  .sync-status__spin {
    animation: none;
  }
}

/* Phones: the icon and count only (the label is in aria-label). */
@media (max-width: 599px) {
  .sync-status__label {
    display: none;
  }
}
</style>
