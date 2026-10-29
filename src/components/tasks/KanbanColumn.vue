<script setup>
import { ref, useId, watch } from 'vue'
import TaskCard from './TaskCard.vue'
import TaskStatusBadge from './TaskStatusBadge.vue'

const props = defineProps({
  /** { key, label, tasks } from groupTasksByStatus() */
  column: { type: Object, required: true },
  usersById: { type: Object, default: () => ({}) },
  /** Pass to show each card's project (My Tasks). */
  projectsById: { type: Object, default: null },
  taskLink: { type: Function, required: true },
  /** The task currently being dragged anywhere on the board, or null. */
  draggingTask: { type: Object, default: null },
  /** (task) => boolean: may this card be dragged to another column? */
  canMove: { type: Function, default: () => true },
})

const emit = defineEmits(['drop', 'dragstart', 'dragend'])

const headingId = useId()
const isDropTarget = ref(false)

// Only react to drags that started on this board (not files or text from elsewhere).
function handleDragOver(event) {
  if (!props.draggingTask) return
  event.preventDefault()
  event.dataTransfer.dropEffect = 'move'
  isDropTarget.value = true
}

function handleDragLeave(event) {
  if (!event.currentTarget.contains(event.relatedTarget)) isDropTarget.value = false
}

function handleDrop(event) {
  if (!props.draggingTask) return
  event.preventDefault()
  isDropTarget.value = false
  emit('drop', props.column.key)
}

watch(
  () => props.draggingTask,
  (task) => {
    if (!task) isDropTarget.value = false
  },
)
</script>

<template>
  <section
    class="kanban-column"
    :class="{
      'is-drop-target': isDropTarget,
      'is-source': draggingTask?.status === column.key,
    }"
    :aria-labelledby="headingId"
    @dragover="handleDragOver"
    @dragleave="handleDragLeave"
    @drop="handleDrop"
  >
    <header class="kanban-column__header">
      <h2 :id="headingId" class="kanban-column__title">
        <TaskStatusBadge :status="column.key" />
        <span class="visually-hidden">, {{ column.tasks.length }} tasks</span>
      </h2>
      <span class="kanban-column__count" aria-hidden="true">{{ column.tasks.length }}</span>
    </header>

    <ul v-if="column.tasks.length" role="list" class="kanban-column__list">
      <li v-for="task in column.tasks" :key="task.id">
        <TaskCard
          :task="task"
          :assignee="task.assigneeId ? (usersById[task.assigneeId] ?? null) : null"
          :project="projectsById ? (projectsById[task.projectId] ?? null) : null"
          :to="taskLink(task)"
          :dragging="draggingTask?.id === task.id"
          :movable="canMove(task)"
          @dragstart="emit('dragstart', $event)"
          @dragend="emit('dragend')"
        />
      </li>
    </ul>
    <p v-else class="kanban-column__empty">{{ draggingTask ? 'Drop here' : 'No tasks' }}</p>
  </section>
</template>

<style scoped>
.kanban-column {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-3);
  border: 1px dashed transparent;
  border-radius: var(--radius-lg);
  background: var(--color-gray-100);
  scroll-snap-align: start;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease;
}

.kanban-column.is-drop-target:not(.is-source) {
  border-color: var(--color-primary-500);
  background: var(--color-primary-50);
}

.kanban-column__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  padding: 0 var(--space-1);
}

.kanban-column__title {
  font-size: inherit;
}

.kanban-column__count {
  min-width: 24px;
  padding: 1px 8px;
  border-radius: var(--radius-full);
  background: var(--color-bg-surface);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  text-align: center;
}

.kanban-column__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
}

.kanban-column__empty {
  padding: var(--space-6) var(--space-3);
  border: 1px dashed var(--color-border-strong);
  border-radius: var(--radius-md);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  text-align: center;
}
</style>
