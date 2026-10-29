<script setup>
/*
 * Kanban board: one column per status. Dragging a card to another column
 * emits `move-task`; the page saves it. Cards inside a column are sorted
 * by priority and due date (manual ordering isn't supported yet).
 */
import { computed, ref } from 'vue'
import KanbanColumn from './KanbanColumn.vue'
import { TASK_STATUSES } from '@/constants/taskMeta.js'
import { groupTasksByStatus } from '@/utils/taskFilters.js'

const props = defineProps({
  tasks: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  projectsById: { type: Object, default: null },
  taskLink: { type: Function, required: true },
  loading: { type: Boolean, default: false },
  /** (task) => boolean: may this person change the task's status? Others can't be dragged. */
  canMove: { type: Function, default: () => true },
})

const emit = defineEmits(['move-task'])

const draggingTask = ref(null)
const columns = computed(() => groupTasksByStatus(props.tasks))

function handleDrop(statusKey) {
  const task = draggingTask.value
  draggingTask.value = null
  if (task && task.status !== statusKey && props.canMove(task)) emit('move-task', { task, status: statusKey })
}
</script>

<template>
  <div v-if="loading" class="kanban" aria-label="Loading board">
    <div v-for="status in TASK_STATUSES" :key="status.key" class="kanban-skeleton">
      <span class="skeleton" style="width: 90px; height: 22px" />
      <span v-for="n in 3" :key="n" class="skeleton" style="height: 88px" />
    </div>
  </div>

  <div v-else class="kanban" role="region" aria-label="Task board" tabindex="0">
    <KanbanColumn
      v-for="column in columns"
      :key="column.key"
      :column="column"
      :users-by-id="usersById"
      :projects-by-id="projectsById"
      :task-link="taskLink"
      :dragging-task="draggingTask"
      :can-move="canMove"
      @dragstart="draggingTask = $event"
      @dragend="draggingTask = null"
      @drop="handleDrop"
    />
  </div>
</template>

<style scoped>
/* Columns scroll sideways when they don't fit (and on phones, one column at a time). */
.kanban {
  /* Containing block for absolutely positioned children (e.g. screen-reader-only
     text), so columns off to the side can't widen the whole page. */
  position: relative;
  display: grid;
  grid-auto-columns: minmax(208px, 1fr); /* all 5 columns fit at 1440px with the full sidebar */
  grid-auto-flow: column;
  align-items: start;
  gap: var(--space-3);
  overflow-x: auto;
  padding-bottom: var(--space-3);
  scroll-snap-type: x proximity;
}

.kanban:focus-visible {
  outline-offset: 4px;
}

.kanban-skeleton {
  display: grid;
  gap: var(--space-2);
  padding: var(--space-3);
  border-radius: var(--radius-lg);
  background: var(--color-gray-100);
}

.kanban-skeleton .skeleton {
  background: var(--color-gray-200);
}

@media (max-width: 639px) {
  .kanban {
    grid-auto-columns: min(84vw, 320px);
    scroll-snap-type: x mandatory;
  }
}
</style>
