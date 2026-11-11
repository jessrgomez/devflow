<script setup>
/*
 * Test cases grouped by suite, each with its newest result and a Run / Retest button.
 * On narrow containers every row is restyled as a stacked card (see CSS); the
 * explicit ARIA roles keep table semantics, which some browsers drop when
 * a table's `display` changes.
 */
import AppIcon from '@/components/base/AppIcon.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import TaskPriority from '@/components/tasks/TaskPriority.vue'
import BugHandoffNote from './BugHandoffNote.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import TestResultBadge from './TestResultBadge.vue'
import { formatRelativeTime } from '@/utils/dates.js'

defineProps({
  /** [{ suite, rows }] from groupRowsBySuite() */
  groups: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  projectKey: { type: String, required: true },
  /** (row) => route location that opens the test case details */
  caseLink: { type: Function, required: true },
  loading: { type: Boolean, default: false },
  /** False when the person's role can't record results in this project. */
  canRun: { type: Boolean, default: true },
})

const emit = defineEmits(['run'])
</script>

<template>
  <div class="table-wrap">
    <table class="case-table" role="table" :aria-busy="loading">
      <caption class="visually-hidden">Test cases by suite, with their latest result</caption>
      <thead role="rowgroup">
        <tr role="row">
          <th role="columnheader" scope="col" class="col-id">ID</th>
          <th role="columnheader" scope="col" class="col-title">Test case</th>
          <th role="columnheader" scope="col" class="col-priority">Priority</th>
          <th role="columnheader" scope="col" class="col-result">Last result</th>
          <th role="columnheader" scope="col" class="col-run">Last run</th>
          <th role="columnheader" scope="col" class="col-action"><span class="visually-hidden">Actions</span></th>
        </tr>
      </thead>

      <tbody v-if="loading" role="rowgroup">
        <tr v-for="n in 6" :key="n" role="row" class="case-row">
          <td role="cell" class="col-id"><span class="skeleton" style="width: 52px; height: 14px" /></td>
          <td role="cell" class="col-title"><span class="skeleton" style="width: 80%; height: 14px" /></td>
          <td role="cell" class="col-priority"><span class="skeleton" style="width: 60px; height: 14px" /></td>
          <td role="cell" class="col-result"><span class="skeleton" style="width: 76px; height: 22px" /></td>
          <td role="cell" class="col-run"><span class="skeleton" style="width: 70px; height: 14px" /></td>
          <td role="cell" class="col-action"><span class="skeleton" style="width: 64px; height: 30px" /></td>
        </tr>
      </tbody>

      <template v-else>
        <tbody v-for="group in groups" :key="group.suite" role="rowgroup">
          <tr role="row" class="suite-row">
            <th role="rowheader" scope="rowgroup" colspan="6" class="suite-row__title">
              {{ group.suite }}
              <span class="suite-row__count">
                {{ group.rows.length }} {{ group.rows.length === 1 ? 'case' : 'cases' }}
              </span>
            </th>
          </tr>

          <tr v-for="row in group.rows" :key="row.id" role="row" class="case-row">
            <td role="cell" class="col-id"><span class="task-key">{{ row.key }}</span></td>
            <td role="cell" class="col-title">
              <RouterLink :to="caseLink(row)" class="task-link case-title" :data-case-key="row.key">
                {{ row.title }}
              </RouterLink>
              <span v-if="row.linkedTask" class="case-tests">
                Tests <TaskKeyLink :task="row.linkedTask" :project-key="projectKey" />
              </span>
            </td>
            <td role="cell" class="col-priority"><TaskPriority :priority="row.priority" /></td>
            <td role="cell" class="col-result">
              <TestResultBadge :status="row.status" />
              <BaseBadge
                v-if="row.latestResult?.pendingSync"
                tone="amber"
                icon="clock"
                title="This result hasn’t been sent to the server yet."
              >
                Pending sync
              </BaseBadge>
              <BugHandoffNote :row="row" :project-key="projectKey" />
            </td>
            <td role="cell" class="col-run">
              <template v-if="row.latestResult">
                <time :datetime="row.latestResult.executedAt">{{ formatRelativeTime(row.latestResult.executedAt) }}</time>
                <span class="run-by">{{ usersById[row.latestResult.executedById]?.name ?? 'Someone' }}</span>
              </template>
              <span v-else class="run-by">Never run</span>
            </td>
            <td role="cell" class="col-action">
              <!-- Running a failed case again is a retest; it's highlighted once the fix is ready. -->
              <button
                v-if="canRun"
                type="button"
                class="btn btn--sm"
                :class="row.readyForRetest ? 'btn--primary' : 'btn--secondary'"
                :aria-label="`${row.status === 'failed' ? 'Retest' : 'Run'} ${row.key}`"
                @click="emit('run', row)"
              >
                <AppIcon :name="row.status === 'failed' ? 'refresh' : 'play'" :size="14" />
                {{ row.status === 'failed' ? 'Retest' : 'Run' }}
              </button>
            </td>
          </tr>
        </tbody>
      </template>
    </table>
  </div>
</template>

<style scoped>
/* Responds to the available width, not the window, because the sidebar takes space. */
.table-wrap {
  container-type: inline-size;
}

.case-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--text-base);
}

.case-table thead th {
  padding: var(--space-2) var(--space-4);
  border-bottom: 1px solid var(--color-border);
  background: var(--color-bg-subtle);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.04em;
  text-align: left;
  text-transform: uppercase;
  white-space: nowrap;
}

.case-table td {
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--color-gray-100);
  vertical-align: top;
}

.case-table th:first-child,
.case-table td:first-child {
  padding-left: var(--space-5);
}

.case-table th:last-child,
.case-table td:last-child {
  padding-right: var(--space-5);
}

.case-table tbody:last-child tr:last-child td {
  border-bottom: 0;
}

.case-row:hover td {
  background: var(--color-bg-subtle);
}

.suite-row__title {
  padding: var(--space-4) var(--space-5) var(--space-2);
  border-bottom: 1px solid var(--color-border);
  color: var(--color-text);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
  text-align: left;
}

.suite-row__count {
  margin-left: var(--space-2);
  color: var(--color-text-muted);
  font-weight: var(--weight-regular);
}

.col-id,
.col-priority,
.col-run,
.col-action {
  white-space: nowrap;
}

.col-id {
  padding-top: calc(var(--space-3) + 3px);
}

.col-action {
  text-align: right;
}

.case-title {
  display: block;
  font-weight: var(--weight-medium);
  overflow-wrap: anywhere;
}

.case-tests {
  display: block;
  margin-top: 2px;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.col-result {
  min-width: 150px;
}

.col-result :deep(.handoff) {
  margin-top: 6px;
}

.col-run time {
  display: block;
  color: var(--color-gray-700);
  font-size: var(--text-sm);
}

.run-by {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

/* Narrow containers (phones, tablet portrait): each case becomes a stacked card. */
@container (max-width: 700px) {
  .case-table,
  .case-table tbody,
  .case-table tr,
  .case-table th,
  .case-table td {
    display: block;
  }

  .case-table thead {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
  }

  .suite-row__title {
    padding: var(--space-4) var(--space-4) var(--space-2);
    background: var(--color-bg-subtle);
  }

  .case-table .case-row {
    display: grid;
    grid-template-areas:
      'id priority'
      'title title'
      'result result'
      'run action';
    grid-template-columns: minmax(0, 1fr) auto;
    align-items: center;
    gap: var(--space-2) var(--space-3);
    padding: var(--space-3) var(--space-4);
    border-bottom: 1px solid var(--color-gray-100);
  }

  .case-table tbody:last-child .case-row:last-child {
    border-bottom: 0;
  }

  .case-table .case-row td,
  .case-table .case-row td:first-child,
  .case-table .case-row td:last-child {
    padding: 0;
    border: 0;
  }

  .case-row:hover td {
    background: transparent;
  }

  .case-row:hover {
    background: var(--color-bg-subtle);
  }

  .col-id {
    grid-area: id;
  }

  .col-title {
    grid-area: title;
  }

  .col-priority {
    grid-area: priority;
    justify-self: end;
  }

  .col-result {
    display: flex !important;
    grid-area: result;
    flex-wrap: wrap;
    align-items: center;
    gap: var(--space-2);
    min-width: 0;
  }

  .col-result :deep(.handoff) {
    margin-top: 0;
  }

  .col-run {
    grid-area: run;
  }

  .col-run time {
    display: inline;
    margin-right: var(--space-1);
  }

  .col-action {
    grid-area: action;
    justify-self: end;
  }
}
</style>
