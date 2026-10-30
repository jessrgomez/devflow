<script setup>
/*
 * QA verification results: the test runs that found, retested or reopened this
 * bug (recorded in the QA Center), newest first, with their evidence.
 */
import { computed } from 'vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import EvidenceList from '@/components/qa/EvidenceList.vue'
import { getResultMeta } from '@/constants/qaMeta.js'
import { formatDateTime } from '@/utils/dates.js'

const props = defineProps({
  /** [{ result, testCaseKey, testCaseTitle }] from the API, oldest first */
  runs: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  projectKey: { type: String, default: '' },
  /** loading | success | error */
  status: { type: String, default: 'loading' },
  errorMessage: { type: String, default: '' },
})

defineEmits(['retry'])

const newestFirst = computed(() => [...props.runs].reverse())
</script>

<template>
  <div v-if="status === 'loading'" class="qa-runs" aria-label="Loading QA results">
    <span v-for="n in 2" :key="n" class="skeleton" style="height: 40px" />
  </div>

  <StateMessage
    v-else-if="status === 'error'"
    variant="error"
    compact
    title="QA results couldn't be loaded"
    :description="errorMessage"
    retryable
    @retry="$emit('retry')"
  />

  <p v-else-if="runs.length === 0" class="qa-runs__empty">
    No test runs refer to this bug yet. Tests recorded in the QA Center that find, retest or reopen it show here.
  </p>

  <ol v-else role="list" class="qa-runs">
    <li v-for="run in newestFirst" :key="run.result.id" class="qa-runs__item">
      <div class="qa-runs__head">
        <BaseBadge :tone="getResultMeta(run.result.status).tone" dot>
          {{ getResultMeta(run.result.status).label }}<template v-if="run.result.retestOfResultId"> (retest)</template>
        </BaseBadge>
        <RouterLink
          v-if="run.testCaseKey && projectKey"
          :to="{ name: 'qa', params: { projectKey }, query: { case: run.testCaseKey } }"
          class="task-link qa-runs__case"
        >
          <span class="task-key">{{ run.testCaseKey }}</span> {{ run.testCaseTitle }}
        </RouterLink>
      </div>
      <p v-if="run.result.notes" class="qa-runs__notes">{{ run.result.notes }}</p>
      <EvidenceList v-if="run.result.evidence?.length" :items="run.result.evidence" />
      <p class="qa-runs__meta">
        {{ usersById[run.result.executedById]?.name ?? 'Someone' }} · {{ formatDateTime(run.result.executedAt) }}
      </p>
    </li>
  </ol>
</template>

<style scoped>
.qa-runs {
  display: grid;
  gap: var(--space-3);
}

.qa-runs__empty {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.qa-runs__item {
  display: grid;
  gap: var(--space-2);
  padding-bottom: var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.qa-runs__item:last-child {
  padding-bottom: 0;
  border-bottom: none;
}

.qa-runs__head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
}

.qa-runs__case {
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.qa-runs__notes {
  font-size: var(--text-sm);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.qa-runs__meta {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}
</style>
