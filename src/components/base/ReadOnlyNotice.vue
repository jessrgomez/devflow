<script setup>
/* Explains why a page shows no create/edit controls for this person. */
import AppIcon from './AppIcon.vue'

defineProps({
  message: { type: String, required: true },
})
</script>

<template>
  <p class="read-only-notice" role="note">
    <AppIcon name="shield" :size="16" />
    <span><strong>View only.</strong> {{ message }}</span>
  </p>
</template>

<style scoped>
.read-only-notice {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.read-only-notice :deep(.app-icon) {
  flex-shrink: 0;
  margin-top: 2px;
  color: var(--color-text-muted);
}

.read-only-notice strong {
  color: var(--color-text);
}
</style>
