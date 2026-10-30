<script setup>
/* A bug's history, oldest first: reported, edited, files attached and each workflow step with its note. */
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { getBugStatusMeta } from '@/constants/bugMeta.js'
import { formatDateTime } from '@/utils/dates.js'

defineProps({
  events: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  /** loading | success | error */
  status: { type: String, default: 'loading' },
  errorMessage: { type: String, default: '' },
})

defineEmits(['retry'])
</script>

<template>
  <div v-if="status === 'loading'" class="history" aria-label="Loading history">
    <span v-for="n in 3" :key="n" class="skeleton" style="height: 36px" />
  </div>

  <StateMessage
    v-else-if="status === 'error'"
    variant="error"
    compact
    title="The history couldn't be loaded"
    :description="errorMessage"
    retryable
    @retry="$emit('retry')"
  />

  <p v-else-if="events.length === 0" class="history__empty">No history recorded yet.</p>

  <ol v-else role="list" class="history">
    <li v-for="event in events" :key="event.id" class="history__item">
      <BaseAvatar :user="usersById[event.actorId] ?? null" :size="24" decorative />
      <div class="history__body">
        <p class="history__line">
          <strong>{{ usersById[event.actorId]?.name ?? 'Someone' }}</strong>
          {{ event.summary }}
          <template v-if="event.type === 'transition'">
            <BaseBadge :tone="getBugStatusMeta(event.toStatus).tone" dot>
              {{ getBugStatusMeta(event.toStatus).label }}
            </BaseBadge>
          </template>
        </p>
        <p v-if="event.note" class="history__note">{{ event.note }}</p>
        <time class="history__time" :datetime="event.createdAt">{{ formatDateTime(event.createdAt) }}</time>
      </div>
    </li>
  </ol>
</template>

<style scoped>
.history {
  display: grid;
  gap: var(--space-3);
}

.history__empty {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.history__item {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: var(--space-3);
  align-items: start;
}

.history__body {
  display: grid;
  gap: 2px;
  min-width: 0;
}

.history__line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0 var(--space-1);
  font-size: var(--text-sm);
}

.history__note {
  padding: var(--space-2) var(--space-3);
  border-left: 3px solid var(--color-border);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.history__time {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}
</style>
