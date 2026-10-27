<script setup>
import { computed } from 'vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import ProgressBar from '@/components/base/ProgressBar.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { formatDateRange } from '@/utils/dates.js'

const props = defineProps({
  /** Output of computeSprintProgress(), or null when there is no active sprint. */
  sprint: { type: Object, default: null },
  loading: { type: Boolean, default: false },
})

// Only statuses with tasks get a bar segment; the legend still lists every status.
const segments = computed(() =>
  (props.sprint?.breakdown ?? []).filter((status) => status.count > 0),
)

const daysLeftLabel = computed(() => {
  const days = props.sprint?.daysLeft ?? 0
  if (days === 0) return 'Ends today'
  return `${days} ${days === 1 ? 'day' : 'days'} left`
})
</script>

<template>
  <BasePanel
    title="Current sprint"
    :subtitle="sprint && !loading ? formatDateRange(sprint.startDate, sprint.endDate) : ''"
  >
    <template v-if="sprint && !loading" #actions>
      <BaseBadge tone="blue">Day {{ sprint.currentDay }} of {{ sprint.totalDays }}</BaseBadge>
    </template>

    <div v-if="loading" class="sprint-skeleton" aria-label="Loading sprint">
      <span class="skeleton" style="width: 40%; height: 18px" />
      <span class="skeleton" style="width: 85%; height: 14px" />
      <span class="skeleton" style="width: 100%; height: 8px; margin-top: 12px" />
      <span class="skeleton" style="width: 100%; height: 56px; margin-top: 8px" />
    </div>

    <StateMessage
      v-else-if="!sprint"
      compact
      icon="sprint"
      title="No active sprint"
      description="Once a sprint starts, its progress and scope will show up here."
    />

    <div v-else class="sprint">
      <p class="sprint__name">{{ sprint.name }}</p>
      <p class="sprint__goal">{{ sprint.goal }}</p>

      <div class="sprint__progress-head">
        <span class="sprint__percent">{{ sprint.percentDone }}% done</span>
        <span class="sprint__points">{{ sprint.donePoints }} / {{ sprint.totalPoints }} points</span>
      </div>
      <ProgressBar :value="sprint.percentDone" label="Sprint story points completed" />

      <p class="sprint__section-label">
        {{ sprint.taskCount }} tasks by status
      </p>
      <div class="status-bar" aria-hidden="true">
        <span
          v-for="segment in segments"
          :key="segment.key"
          class="status-bar__segment"
          :class="`status-bar__segment--${segment.key}`"
          :style="{ flexGrow: segment.count }"
        />
      </div>
      <ul role="list" class="status-legend">
        <li v-for="status in sprint.breakdown" :key="status.key" class="status-legend__item">
          <span class="status-legend__swatch" :class="`status-bar__segment--${status.key}`" />
          <span class="status-legend__label">{{ status.label }}</span>
          <span class="status-legend__count">{{ status.count }}</span>
        </li>
      </ul>

      <p class="sprint__footer">{{ daysLeftLabel }}</p>
    </div>
  </BasePanel>
</template>

<style scoped>
.sprint-skeleton {
  display: grid;
  gap: var(--space-2);
}

.sprint__name {
  color: var(--color-text);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
}

.sprint__goal {
  margin-top: 2px;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.sprint__progress-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-top: var(--space-5);
  margin-bottom: var(--space-2);
}

.sprint__percent {
  color: var(--color-text);
  font-weight: var(--weight-semibold);
}

.sprint__points {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
}

.sprint__section-label {
  margin-top: var(--space-5);
  margin-bottom: var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.status-bar {
  display: flex;
  gap: 2px;
  height: 10px;
  overflow: hidden;
  border-radius: var(--radius-full);
  background: var(--color-gray-100);
}

.status-bar__segment {
  flex-basis: 0;
}

.status-bar__segment--todo {
  background: var(--color-gray-300);
}
.status-bar__segment--in_progress {
  background: var(--color-primary-500);
}
.status-bar__segment--in_review {
  background: #7a5af8;
}
.status-bar__segment--qa {
  background: #f5b546;
}
.status-bar__segment--done {
  background: var(--color-teal-500);
}

.status-legend {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(110px, 1fr));
  gap: var(--space-2) var(--space-4);
  margin-top: var(--space-3);
}

.status-legend__item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-sm);
}

.status-legend__swatch {
  width: 10px;
  height: 10px;
  flex-shrink: 0;
  border-radius: 3px;
}

.status-legend__label {
  color: var(--color-text-secondary);
}

.status-legend__count {
  margin-left: auto;
  color: var(--color-text);
  font-weight: var(--weight-semibold);
  font-variant-numeric: tabular-nums;
}

.sprint__footer {
  margin-top: var(--space-4);
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-gray-100);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}
</style>
