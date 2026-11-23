<script setup>
/*
 * Android app: what a page shows from this phone (Step 9), worded the same in My Tasks, Issues &
 * Bugs and the QA Center: offline, the saved data and when it was last brought up to date (or that
 * it's being loaded); online or offline, that some changes are saved on this device and haven't
 * been synchronized. `pending`: how many of the page's changes wait (from its queue overlay).
 * The slot adds what's particular to the page (e.g. what can't be done offline).
 */
import { computed } from 'vue'
import AppIcon from './AppIcon.vue'
import { formatDateTime, formatRelativeTime } from '@/utils/dates.js'

const props = defineProps({
  offline: { type: Boolean, default: false },
  /** When the data on the phone was last brought up to date (ISO time), or null. */
  cachedAt: { type: String, default: null },
  loading: { type: Boolean, default: false },
  pending: { type: Number, default: 0 },
  /** Online, with changes waiting: what that means on this page (e.g. they can't be changed until sent). */
  onlineHint: { type: String, default: '' },
})

const when = computed(() =>
  props.cachedAt ? `${formatDateTime(props.cachedAt)} (${formatRelativeTime(props.cachedAt)})` : '',
)
const PENDING = 'Some changes are saved on this device and have not yet been synchronized.'
</script>

<template>
  <p v-if="offline" class="offline-data-note" role="status">
    <AppIcon name="wifi-off" :size="14" />
    <span>
      <template v-if="loading && !cachedAt">Loading saved records…</template>
      <template v-else-if="when">Showing locally saved data from {{ when }}.</template>
      <template v-else>Showing locally saved data.</template>
      <slot />
      <!-- The space as text: Vue drops a template's leading whitespace ("ago).Some" on the emulator, Step 10). -->
      <template v-if="pending">{{ ' ' + PENDING }}</template>
    </span>
  </p>
  <p v-else-if="pending" class="offline-data-note" role="status">
    <AppIcon name="clock" :size="14" />
    <span>{{ PENDING }}<template v-if="onlineHint">{{ ' ' + onlineHint }}</template></span>
  </p>
</template>

<style scoped>
.offline-data-note {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  margin: 0 0 var(--space-4);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.offline-data-note :deep(svg) {
  flex-shrink: 0;
  margin-top: 3px;
}
</style>
