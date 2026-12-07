<script setup>
/*
 * A row of counts for a meeting workflow's summary ("Submitted 4", "Critical 1"). Each count comes
 * from the API (the records themselves); a missing one shows "—" rather than a guess.
 */
defineProps({
  /** [{ label, value (number, text or null), tone?: 'red' | 'amber' | 'teal', hint? }] */
  items: { type: Array, required: true },
  label: { type: String, required: true },
})
</script>

<template>
  <dl class="workflow-stats" :aria-label="label">
    <div v-for="item in items" :key="item.label" class="workflow-stats__item" :class="item.tone && `is-${item.tone}`">
      <dt class="workflow-stats__label">{{ item.label }}</dt>
      <dd class="workflow-stats__value">{{ item.value ?? '—' }}</dd>
      <dd v-if="item.hint" class="workflow-stats__hint">{{ item.hint }}</dd>
    </div>
  </dl>
</template>

<style scoped>
.workflow-stats {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(118px, 1fr));
  gap: var(--space-2);
  margin: 0;
}

.workflow-stats__item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.workflow-stats__label {
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
}

.workflow-stats__value {
  margin: 0;
  color: var(--color-text);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
}

.workflow-stats__hint {
  margin: 0;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.workflow-stats__item.is-red .workflow-stats__value {
  color: var(--tone-red-fg);
}

.workflow-stats__item.is-amber .workflow-stats__value {
  color: var(--tone-amber-fg);
}

.workflow-stats__item.is-teal .workflow-stats__value {
  color: var(--tone-teal-fg);
}
</style>
