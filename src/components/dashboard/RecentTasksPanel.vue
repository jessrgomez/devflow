<script setup>
import { computed } from 'vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import TaskPriority from '@/components/tasks/TaskPriority.vue'
import TaskStatusBadge from '@/components/tasks/TaskStatusBadge.vue'
import TaskTypeIcon from '@/components/tasks/TaskTypeIcon.vue'
import { selectRecentTasks } from '@/utils/dashboardMetrics.js'

const props = defineProps({
  tasks: { type: Array, default: () => [] },
  /** Map of userId -> user, used to show assignees. */
  usersById: { type: Object, default: () => ({}) },
  loading: { type: Boolean, default: false },
  /** Used to link each task to its card on the project board. */
  projectKey: { type: String, default: null },
  /**
   * Tasks already chosen and ordered (e.g. the testing queue); shown as given, up to `limit`.
   * Without it, the most recently updated of `tasks` are shown.
   */
  items: { type: Array, default: null },
  limit: { type: Number, default: 6 },
  title: { type: String, default: 'Recent tasks' },
  subtitle: { type: String, default: 'Most recently updated in this project' },
  emptyTitle: { type: String, default: 'No tasks in this project yet' },
  emptyDescription: { type: String, default: 'Tasks appear here as soon as the team starts creating them.' },
})

function taskLink(task) {
  return { name: 'project-board', params: { projectKey: props.projectKey }, query: { task: task.key } }
}

const rows = computed(() =>
  (props.items ? props.items.slice(0, props.limit) : selectRecentTasks(props.tasks, props.limit)).map((task) => ({
    ...task,
    assignee: task.assigneeId ? (props.usersById[task.assigneeId] ?? null) : null,
  })),
)
</script>

<template>
  <BasePanel :title="title" :subtitle="subtitle" flush>
    <StateMessage v-if="!loading && rows.length === 0" compact :title="emptyTitle" :description="emptyDescription" />

    <!--
      On narrow panels each row is restyled as a stacked card (see CSS).
      The explicit ARIA roles keep table semantics for screen readers,
      which some browsers drop when a table's `display` is changed.
    -->
    <div v-else class="table-wrap">
      <table class="task-table" role="table" :aria-busy="loading">
        <caption class="visually-hidden">{{ title }}</caption>
        <thead role="rowgroup">
          <tr role="row">
            <th role="columnheader" scope="col" class="col-id">ID</th>
            <th role="columnheader" scope="col" class="col-title">Title</th>
            <th role="columnheader" scope="col" class="col-assignee">Assignee</th>
            <th role="columnheader" scope="col" class="col-priority">Priority</th>
            <th role="columnheader" scope="col" class="col-status">Status</th>
          </tr>
        </thead>

        <tbody v-if="loading" role="rowgroup">
          <tr v-for="n in 5" :key="n" role="row">
            <td role="cell" class="col-id"><span class="skeleton" style="width: 60px; height: 14px" /></td>
            <td role="cell" class="col-title"><span class="skeleton" style="width: 85%; height: 14px" /></td>
            <td role="cell" class="col-assignee"><span class="skeleton" style="width: 96px; height: 24px" /></td>
            <td role="cell" class="col-priority"><span class="skeleton" style="width: 56px; height: 14px" /></td>
            <td role="cell" class="col-status"><span class="skeleton" style="width: 76px; height: 22px" /></td>
          </tr>
        </tbody>

        <tbody v-else role="rowgroup">
          <tr v-for="task in rows" :key="task.id" role="row">
            <td role="cell" class="col-id">
              <span class="task-key">{{ task.key }}</span>
            </td>
            <td role="cell" class="col-title">
              <span class="task-title">
                <TaskTypeIcon :type="task.type" />
                <RouterLink v-if="projectKey" :to="taskLink(task)" class="task-link">{{ task.title }}</RouterLink>
                <span v-else>{{ task.title }}</span>
              </span>
            </td>
            <td role="cell" class="col-assignee">
              <span class="assignee" :title="task.assignee?.name ?? 'Unassigned'">
                <BaseAvatar :user="task.assignee" :size="24" decorative />
                <span class="assignee__name">{{ task.assignee?.name ?? 'Unassigned' }}</span>
              </span>
            </td>
            <td role="cell" class="col-priority"><TaskPriority :priority="task.priority" /></td>
            <td role="cell" class="col-status"><TaskStatusBadge :status="task.status" /></td>
          </tr>
        </tbody>
      </table>
    </div>
  </BasePanel>
</template>

<style scoped>
/* Responds to the panel's width, not the window, because the sidebar changes the space available. */
.table-wrap {
  container-type: inline-size;
}

.task-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--text-base);
}

.task-table th {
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

.task-table td {
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--color-gray-100);
  vertical-align: middle;
}

.task-table th:first-child,
.task-table td:first-child {
  padding-left: var(--space-5);
}

.task-table th:last-child,
.task-table td:last-child {
  padding-right: var(--space-5);
}

.task-table tbody tr:last-child td {
  border-bottom: 0;
}

.task-table tbody tr:hover td {
  background: var(--color-bg-subtle);
}

.col-id,
.col-assignee,
.col-priority,
.col-status {
  white-space: nowrap;
}

.task-title {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  color: var(--color-text);
  font-weight: var(--weight-medium);
}

.task-title :deep(.task-type) {
  margin-top: 2px;
}

.assignee {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  max-width: 160px;
}

.assignee__name {
  overflow: hidden;
  color: var(--color-gray-700);
  font-size: var(--text-sm);
  text-overflow: ellipsis;
}

/* Medium panels: avatar only (name stays available to screen readers and as a tooltip). */
@container (min-width: 561px) and (max-width: 720px) {
  .assignee__name {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
    white-space: nowrap;
  }
}

/* Narrow panels (phones): every row becomes a stacked card, so no column is hidden. */
@container (max-width: 560px) {
  .task-table,
  .task-table tbody,
  .task-table tr,
  .task-table td {
    display: block;
  }

  .task-table thead {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
  }

  .task-table tbody tr {
    display: grid;
    grid-template-areas:
      'id status'
      'title title'
      'assignee priority';
    grid-template-columns: minmax(0, 1fr) auto;
    align-items: center;
    gap: var(--space-2) var(--space-3);
    padding: var(--space-3) var(--space-4);
    border-bottom: 1px solid var(--color-gray-100);
  }

  .task-table tbody tr:last-child {
    border-bottom: 0;
  }

  .task-table td,
  .task-table td:first-child,
  .task-table td:last-child {
    padding: 0;
    border: 0;
  }

  .task-table tbody tr:hover td {
    background: transparent;
  }

  .task-table tbody tr:hover {
    background: var(--color-bg-subtle);
  }

  .col-id {
    grid-area: id;
  }

  .col-title {
    grid-area: title;
  }

  .col-assignee {
    grid-area: assignee;
    min-width: 0;
  }

  .col-priority {
    grid-area: priority;
    justify-self: end;
  }

  .col-status {
    grid-area: status;
    justify-self: end;
  }
}
</style>
