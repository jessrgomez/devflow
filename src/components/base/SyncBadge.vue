<script setup>
/*
 * Android app: where a record's change saved on this phone stands (Step 9), on the record itself:
 * Saved locally (offline), Pending sync, Syncing, Sync failed, Conflict, Authorization blocked.
 * The state is the queue's (syncStore, the one source of truth), found by the record's id; until
 * the store has read it, `pending` (the page's own overlay) shows Pending sync. Nothing shows once
 * the change is sent (the top bar says Synced). A change that needs the person opens the Sync panel.
 */
import { computed } from 'vue'
import { recordSyncState } from '@/offline/syncPlan.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useSyncStore } from '@/stores/syncStore.js'
import BaseBadge from './BaseBadge.vue'

const props = defineProps({
  /** The record's id (local-… for one saved only on the phone). */
  entityId: { type: String, default: '' },
  /** The page knows it has a change waiting (its overlay): shown until the queue says more. */
  pending: { type: Boolean, default: false },
})

const sync = useSyncStore()
const auth = useAuthStore()

const STATES = {
  local: { label: 'Saved locally', tone: 'amber', icon: 'clock', hint: 'Saved on this device. It will be sent to the server once DevFlow can reach it.' },
  pending: { label: 'Pending sync', tone: 'amber', icon: 'clock', hint: 'Saved on this device and waiting to be sent to the server.' },
  syncing: { label: 'Syncing', tone: 'blue', icon: 'refresh', hint: 'Being sent to the server now.' },
  failed: { label: 'Sync failed', tone: 'red', icon: 'x-circle', hint: 'This change couldn’t be sent. Open Sync to see why.', opens: true },
  retrying: { label: 'Sync failed', tone: 'amber', icon: 'refresh', hint: 'This change couldn’t be sent yet. It will be tried again.', opens: true },
  conflict: { label: 'Conflict', tone: 'red', icon: 'alert', hint: 'This record was modified on the server. Review the differences before continuing.', opens: true },
  access: { label: 'Authorization blocked', tone: 'orange', icon: 'lock', hint: 'Your permissions have changed, so this change can’t be sent.', opens: true },
}

const op = computed(() => (props.entityId ? (sync.byEntity.get(props.entityId) ?? null) : null))

const state = computed(() => {
  if (!sync.enabled) return null
  const key = recordSyncState(op.value, { offline: auth.isOffline, pending: props.pending })
  return key ? STATES[key] : null
})

function open(event) {
  if (!state.value?.opens || !op.value) return
  event.preventDefault()
  event.stopPropagation() // the badge sits on a card or row that opens the record
  sync.openPanel(op.value.id)
}
</script>

<template>
  <button
    v-if="state?.opens"
    type="button"
    class="sync-badge"
    :title="state.hint"
    :aria-label="`${state.label}. ${state.hint}`"
    @click="open"
  >
    <BaseBadge :tone="state.tone" :icon="state.icon">{{ state.label }}</BaseBadge>
  </button>
  <BaseBadge v-else-if="state" :tone="state.tone" :icon="state.icon" :title="state.hint">{{ state.label }}</BaseBadge>
</template>

<style scoped>
.sync-badge {
  /* Above a card's stretched link (TaskCard), so a tap opens Sync, not the record. */
  position: relative;
  z-index: 1;
  display: inline-flex;
  padding: 0;
  border: 0;
  background: none;
  font: inherit;
  cursor: pointer;
}
</style>
