<script setup>
/*
 * The Android app's note on a Meetings section shown from the copy kept on the phone: offline, or with
 * the server out of reach, and when it was saved there (useMeetingsPageData: syncNoteOf). Plain text.
 * It looks like the other modules' note (base/OfflineDataNote.vue: My Tasks, Issues & Bugs, QA).
 */
import AppIcon from '@/components/base/AppIcon.vue'

defineProps({
  text: { type: String, required: true },
})
</script>

<template>
  <p class="offline-note" role="status">
    <AppIcon name="wifi-off" :size="14" />
    <span>{{ text }}</span>
  </p>
</template>

<style scoped>
.offline-note {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  margin: 0;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.offline-note :deep(svg) {
  flex-shrink: 0;
  margin-top: 3px;
}
</style>
