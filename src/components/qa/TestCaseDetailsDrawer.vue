<script setup>
/*
 * Side panel with everything about one test case: its steps, where it stands
 * now (including the bug it was handed off as) and every result recorded.
 */
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import TaskPriority from '@/components/tasks/TaskPriority.vue'
import BugHandoffNote from './BugHandoffNote.vue'
import TestResultBadge from './TestResultBadge.vue'
import TestResultHistory from './TestResultHistory.vue'
import { formatRelativeTime } from '@/utils/dates.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  /** A row from buildTestCaseRows(), or null if the key in the URL didn't match anything. */
  row: { type: Object, default: null },
  caseKey: { type: String, default: '' },
  /** This case's results, newest first. */
  results: { type: Array, default: () => [] },
  projectKey: { type: String, required: true },
  usersById: { type: Object, default: () => ({}) },
  tasksById: { type: Object, default: () => ({}) },
  /** { tone: 'success' | 'error', message } after recording a result from this panel. */
  feedback: { type: Object, default: null },
  /** Set when the person's role can't change test cases here: the reason to show. */
  readOnlyReason: { type: String, default: '' },
  /** qa.create: shows Edit test case. */
  canEdit: { type: Boolean, default: false },
  /** qa.execute: shows Record result / Retest. */
  canRun: { type: Boolean, default: false },
})

const emit = defineEmits(['close', 'edit', 'record'])

const lastRunBy = computed(() => props.usersById[props.row?.latestResult?.executedById] ?? null)
const createdBy = computed(() => props.usersById[props.row?.createdById] ?? null)
</script>

<template>
  <BaseDialog
    :open="open"
    variant="sheet"
    :title="row ? row.title : 'Test case not found'"
    @close="emit('close')"
  >
    <template v-if="row" #eyebrow>
      <p class="details__eyebrow">
        <AppIcon name="qa" :size="14" />
        <span class="task-key">{{ row.key }}</span>
        · {{ row.suite }}
      </p>
    </template>

    <template v-if="row">
      <section class="details__status" aria-label="Latest result">
        <div class="details__status-line">
          <TestResultBadge :status="row.status" />
          <span v-if="row.latestResult" class="details__muted">
            {{ formatRelativeTime(row.latestResult.executedAt) }} by {{ lastRunBy?.name ?? 'someone' }}
          </span>
          <span v-else class="details__muted">This test hasn’t been run yet.</span>
        </div>
        <BugHandoffNote :row="row" :project-key="projectKey" class="details__handoff" />
        <p v-if="row.readyForRetest" class="details__hint">Run the test again to confirm the fix.</p>
        <p v-else-if="row.status === 'failed' && !row.bugTask" class="details__hint">
          Retest it to hand the failure to developers as a bug.
        </p>

        <p
          class="details__feedback"
          :class="feedback ? `details__feedback--${feedback.tone}` : ''"
          aria-live="polite"
        >
          <template v-if="feedback">{{ feedback.message }}</template>
        </p>
      </section>

      <dl class="details__grid">
        <div>
          <dt>Priority</dt>
          <dd><TaskPriority :priority="row.priority" /></dd>
        </div>
        <div>
          <dt>Tests</dt>
          <dd>
            <template v-if="row.linkedTask">
              <TaskKeyLink :task="row.linkedTask" :project-key="projectKey" />
              <span class="details__linked-title">{{ row.linkedTask.title }}</span>
            </template>
            <span v-else class="details__muted">No linked task</span>
          </dd>
        </div>
        <div>
          <dt>Written by</dt>
          <dd>{{ createdBy?.name ?? '—' }}</dd>
        </div>
        <div>
          <dt>Last updated</dt>
          <dd>
            <time :datetime="row.updatedAt">{{ formatRelativeTime(row.updatedAt) }}</time>
          </dd>
        </div>
      </dl>

      <section v-if="row.preconditions" class="details__section" aria-labelledby="case-preconditions">
        <h3 id="case-preconditions" class="details__section-title">Preconditions</h3>
        <p class="details__text">{{ row.preconditions }}</p>
      </section>

      <section class="details__section" aria-labelledby="case-steps">
        <h3 id="case-steps" class="details__section-title">Steps</h3>
        <ol class="steps">
          <li v-for="(step, index) in row.steps" :key="index" class="steps__item">
            <p class="details__text">{{ step.action }}</p>
            <p class="steps__expected"><strong>Expected:</strong> {{ step.expected }}</p>
          </li>
        </ol>
      </section>

      <section class="details__section" aria-labelledby="case-history">
        <h3 id="case-history" class="details__section-title">
          Results <span class="details__count">{{ results.length }}</span>
        </h3>
        <TestResultHistory
          :results="results"
          :users-by-id="usersById"
          :tasks-by-id="tasksById"
          :project-key="projectKey"
        />
      </section>
    </template>

    <StateMessage
      v-else
      compact
      icon="search"
      :title="`We couldn't find ${caseKey || 'that test case'}`"
      description="It may belong to another project, or the link may be out of date."
    />

    <template v-if="row" #footer>
      <p v-if="readOnlyReason && !canEdit && !canRun" class="details__read-only">{{ readOnlyReason }}</p>
      <template v-else>
        <button v-if="canEdit" type="button" class="btn btn--secondary" @click="emit('edit', row)">
          <AppIcon name="pencil" :size="14" />
          Edit test case
        </button>
        <button v-if="canRun" type="button" class="btn btn--primary" @click="emit('record', row)">
          <AppIcon :name="row.status === 'failed' ? 'refresh' : 'play'" :size="14" />
          {{ row.status === 'failed' ? 'Retest' : 'Record result' }}
        </button>
      </template>
    </template>
  </BaseDialog>
</template>

<style scoped>
.details__eyebrow {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: var(--space-1);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.details__status {
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.details__status-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.details__handoff {
  margin-top: var(--space-2);
  font-size: var(--text-sm);
}

.details__hint {
  margin-top: 4px;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.details__feedback:empty {
  display: none;
}

.details__feedback {
  margin-top: var(--space-2);
  font-size: var(--text-sm);
}

.details__feedback--success {
  color: var(--tone-teal-fg);
}

.details__feedback--error {
  color: var(--tone-red-fg);
}

.details__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-4) var(--space-5);
  margin: var(--space-4) 0 0;
  padding: var(--space-4) 0;
  border-top: 1px solid var(--color-border);
  border-bottom: 1px solid var(--color-border);
}

.details__grid dt {
  margin-bottom: 4px;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.details__grid dd {
  margin: 0;
  color: var(--color-text);
}

.details__linked-title {
  display: block;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.details__muted {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.details__section {
  margin-top: var(--space-5);
}

.details__section-title {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
  font-size: var(--text-md);
}

.details__count {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.details__text {
  color: var(--color-gray-700);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.steps {
  display: grid;
  gap: var(--space-3);
  margin: 0;
  padding-left: var(--space-5);
}

.steps__item::marker {
  color: var(--color-text-muted);
  font-weight: var(--weight-semibold);
}

.steps__expected {
  margin-top: 2px;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.steps__expected strong {
  color: var(--color-gray-700);
  font-weight: var(--weight-semibold);
}

.details__read-only {
  margin-right: auto;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}
</style>
