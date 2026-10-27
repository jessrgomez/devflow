<script setup>
import { computed, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import TaskDueDate from '@/components/tasks/TaskDueDate.vue'
import TaskPriority from '@/components/tasks/TaskPriority.vue'
import TaskStatusBadge from '@/components/tasks/TaskStatusBadge.vue'
import TaskTypeIcon from '@/components/tasks/TaskTypeIcon.vue'
import { MY_TASK_FILTERS, selectMyTasks } from '@/utils/dashboardMetrics.js'

const props = defineProps({
  tasks: { type: Array, default: () => [] },
  userId: { type: String, default: null },
  loading: { type: Boolean, default: false },
  /** Used to link each task to its card on the project board. */
  projectKey: { type: String, default: null },
})

function taskLink(task) {
  return { name: 'project-board', params: { projectKey: props.projectKey }, query: { task: task.key } }
}

const EMPTY_MESSAGES = {
  open: {
    title: 'No open tasks assigned to you',
    description: 'Tasks assigned to you in this project will show up here.',
  },
  week: {
    title: 'Nothing due in the next 7 days',
    description: 'Switch to "All open" to see everything assigned to you.',
  },
  overdue: {
    title: 'Nothing overdue',
    description: 'All of your tasks in this project are on schedule.',
  },
}

const activeFilter = ref('open')

const filters = computed(() =>
  MY_TASK_FILTERS.map((filter) => ({
    ...filter,
    count: selectMyTasks(props.tasks, props.userId, filter.key).length,
  })),
)

const visibleTasks = computed(() => selectMyTasks(props.tasks, props.userId, activeFilter.value))
const emptyMessage = computed(() => EMPTY_MESSAGES[activeFilter.value])
</script>

<template>
  <BasePanel title="My tasks" subtitle="Assigned to you, sorted by due date" flush>
    <template #actions>
      <div class="segmented" role="group" aria-label="Filter my tasks">
        <button
          v-for="filter in filters"
          :key="filter.key"
          type="button"
          class="segmented__option"
          :aria-pressed="activeFilter === filter.key"
          :disabled="loading"
          @click="activeFilter = filter.key"
        >
          {{ filter.label }}
          <span v-if="!loading" class="segmented__count">{{ filter.count }}</span>
        </button>
      </div>
    </template>

    <ul v-if="loading" role="list" class="task-list" aria-label="Loading tasks">
      <li v-for="n in 4" :key="n" class="task-row task-row--skeleton">
        <span class="skeleton" style="width: 16px; height: 16px" />
        <span class="task-row__main">
          <span class="skeleton" style="width: 70%; height: 14px" />
          <span class="skeleton" style="width: 40%; height: 12px; margin-top: 8px" />
        </span>
      </li>
    </ul>

    <StateMessage
      v-else-if="visibleTasks.length === 0"
      compact
      icon="check-circle"
      :title="emptyMessage.title"
      :description="emptyMessage.description"
    />

    <ul v-else role="list" class="task-list">
      <li v-for="task in visibleTasks" :key="task.id" class="task-row">
        <TaskTypeIcon :type="task.type" class="task-row__type" />
        <div class="task-row__main">
          <p class="task-row__title">
            <RouterLink v-if="projectKey" :to="taskLink(task)" class="task-link">{{ task.title }}</RouterLink>
            <template v-else>{{ task.title }}</template>
          </p>
          <p class="task-row__meta">
            <span class="task-key">{{ task.key }}</span>
            <TaskPriority :priority="task.priority" />
            <TaskDueDate :due-date="task.dueDate" />
          </p>
        </div>
        <TaskStatusBadge :status="task.status" class="task-row__status" />
      </li>
    </ul>

    <template #footer>
      <RouterLink to="/my-tasks" class="panel-link">
        View all my tasks
        <AppIcon name="arrow-right" :size="14" />
      </RouterLink>
    </template>
  </BasePanel>
</template>

<style scoped>
/* ---------- Segmented filter ---------- */
.segmented {
  display: inline-flex;
  max-width: 100%;
  overflow-x: auto; /* safety net for very narrow screens or longer labels */
  padding: 3px;
  border-radius: var(--radius-md);
  background: var(--color-gray-100);
}

.segmented__option {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 28px;
  padding: 0 10px;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  white-space: nowrap;
}

.segmented__option:hover:not(:disabled) {
  background: rgba(255, 255, 255, 0.6);
  color: var(--color-text);
}

.segmented__option:active:not(:disabled) {
  background: var(--color-gray-200);
}

.segmented__option:disabled {
  opacity: 0.5;
}

.segmented__option[aria-pressed='true'] {
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-sm);
  color: var(--color-text);
}

.segmented__count {
  min-width: 18px;
  padding: 0 5px;
  border-radius: var(--radius-full);
  background: var(--color-gray-200);
  color: var(--color-gray-700);
  font-size: 11px;
  font-weight: var(--weight-semibold);
  text-align: center;
}

.segmented__option[aria-pressed='true'] .segmented__count {
  background: var(--color-primary-50);
  color: var(--color-primary-700);
}

/* ---------- Task rows ---------- */
.task-list {
  margin: 0;
}

.task-row {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-5);
  border-bottom: 1px solid var(--color-gray-100);
}

.task-row:last-child {
  border-bottom: 0;
}

.task-row__type {
  align-self: flex-start;
  margin-top: 2px;
}

.task-row__main {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}

.task-row__title {
  overflow: hidden;
  color: var(--color-text);
  font-weight: var(--weight-medium);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.task-row__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px var(--space-3);
  margin-top: 2px;
}

.task-row__status {
  flex-shrink: 0;
}


@media (max-width: 479px) {
  .segmented__option {
    gap: 4px;
    padding: 0 7px;
  }

  .task-row {
    flex-wrap: wrap;
    padding: var(--space-3) var(--space-4);
  }

  .task-row__title {
    white-space: normal;
  }

  /* Status drops under the text on small phones */
  .task-row__status {
    margin-left: calc(16px + var(--space-3));
  }
}

/* Smallest phones (e.g. 320px): drop the counts so all three filters fit. */
@media (max-width: 374px) {
  .segmented__count {
    display: none;
  }
}
</style>
