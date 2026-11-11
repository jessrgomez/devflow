<script setup>
/*
 * Every result recorded for one test case, newest first, with notes, evidence and the linked bug.
 * A result recorded offline in the Android app (Step 7) shows "Pending sync" and its phone time.
 */
import BaseBadge from '@/components/base/BaseBadge.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import EvidenceList from './EvidenceList.vue'
import TestResultBadge from './TestResultBadge.vue'
import { getStatusMeta } from '@/constants/taskMeta.js'
import { formatRelativeTime } from '@/utils/dates.js'

defineProps({
  /** Newest first (see resultsForCase). */
  results: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  tasksById: { type: Object, default: () => ({}) },
  projectKey: { type: String, required: true },
})

const exactTimeFormat = new Intl.DateTimeFormat('en-US', { dateStyle: 'medium', timeStyle: 'short' })
</script>

<template>
  <StateMessage
    v-if="results.length === 0"
    compact
    icon="play"
    title="Not run yet"
    description="Results you record will be listed here, with their notes and evidence."
  />

  <ol v-else role="list" class="history">
    <li v-for="result in results" :key="result.id" class="history__item">
      <div class="history__top">
        <TestResultBadge :status="result.status" />
        <BaseBadge v-if="result.retestOfResultId" tone="violet" icon="refresh">Retest</BaseBadge>
        <BaseBadge
          v-if="result.pendingSync"
          tone="amber"
          icon="clock"
          title="This result hasn’t been sent to the server yet."
        >
          Pending sync
        </BaseBadge>
        <span class="history__meta">
          {{ usersById[result.executedById]?.name ?? 'Someone' }} ·
          <!-- A result recorded offline has the phone's time, not yet the server's. -->
          <template v-if="result.localRecordedAt">saved on this phone</template>
          <time :datetime="result.executedAt" :title="exactTimeFormat.format(new Date(result.executedAt))">
            {{ formatRelativeTime(result.executedAt) }}
          </time>
        </span>
      </div>

      <p v-if="result.notes" class="history__notes">{{ result.notes }}</p>

      <p v-if="tasksById[result.bugTaskId]" class="history__bug">
        {{ result.status === 'passed' ? 'Confirmed the fix for' : 'Handed off as' }}
        <TaskKeyLink :task="tasksById[result.bugTaskId]" :project-key="projectKey" />{{ ' ' }}
        <span class="history__bug-status">({{ getStatusMeta(tasksById[result.bugTaskId].status).label }})</span>
      </p>

      <EvidenceList v-if="result.evidence.length" :items="result.evidence" class="history__evidence" />
    </li>
  </ol>
</template>

<style scoped>
.history {
  margin: 0;
}

.history__item {
  padding: var(--space-3) 0;
  border-bottom: 1px solid var(--color-gray-100);
}

.history__item:first-child {
  padding-top: 0;
}

.history__item:last-child {
  border-bottom: 0;
}

.history__top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.history__meta {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.history__notes {
  margin-top: var(--space-2);
  color: var(--color-gray-700);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.history__bug {
  margin-top: var(--space-2);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.history__bug-status {
  color: var(--color-text-muted);
}

.history__evidence {
  margin-top: var(--space-3);
}
</style>
