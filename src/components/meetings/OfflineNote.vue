<script setup>
/*
 * The Android app's note on a Meetings section shown from the copy kept on the phone: offline, or with
 * the server out of reach, and when it was last synced (useMeetingsPageData: syncNoteOf). Plain text.
 */
import AppIcon from '@/components/base/AppIcon.vue'

defineProps({
  text: { type: String, required: true },
})
</script>

<template>
  <p class="offline-note" role="status">
    <AppIcon name="wifi-off" :size="16" />
    <span>{{ text }}</span>
  </p>
</template>

<style scoped>
.offline-note {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  margin: 0;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
  font-size: var(--text-sm);
}

.offline-note svg {
  flex-shrink: 0;
  margin-top: 2px;
}
</style>
