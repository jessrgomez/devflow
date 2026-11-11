<script setup>
/*
 * A card on the Kanban board. The whole card is clickable (the title link
 * is stretched over it) and draggable with a mouse. Keyboard and touch users
 * change status from the task details panel instead.
 */
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import TaskDueDate from './TaskDueDate.vue'
import TaskPriority from './TaskPriority.vue'
import TaskTypeIcon from './TaskTypeIcon.vue'

const props = defineProps({
  task: { type: Object, required: true },
  assignee: { type: Object, default: null },
  /** Shown as a label when the board mixes projects (My Tasks). */
  project: { type: Object, default: null },
  /** Route location that opens this task's details. */
  to: { type: [Object, String], required: true },
  dragging: { type: Boolean, default: false },
  /** False when the person's role can't change this task (it still opens). */
  movable: { type: Boolean, default: true },
})

const emit = defineEmits(['dragstart', 'dragend'])

function handleDragStart(event) {
  event.dataTransfer.effectAllowed = 'move'
  event.dataTransfer.setData('text/plain', props.task.key) // Firefox needs data to start a drag
  emit('dragstart', props.task)
}
</script>

<template>
  <article
    class="task-card"
    :class="{ 'is-dragging': dragging, 'is-movable': movable }"
    :draggable="movable ? 'true' : 'false'"
    @dragstart="handleDragStart"
    @dragend="emit('dragend')"
  >
    <div class="task-card__top">
      <TaskTypeIcon :type="task.type" :size="14" />
      <span class="task-key">{{ task.localDraft ? 'Draft' : task.key }}</span>
      <BaseBadge v-if="task.pendingSync" tone="amber" icon="clock" title="Changes to this task haven’t been sent to the server yet.">
        Pending sync
      </BaseBadge>
      <span v-if="project" class="task-card__project">
        <span class="task-card__project-dot" :style="{ backgroundColor: project.color }" aria-hidden="true" />
        {{ project.name }}
      </span>
    </div>

    <h3 class="task-card__title">
      <RouterLink :to="to" class="task-card__link" draggable="false" :data-task-key="task.key">
        {{ task.title }}
      </RouterLink>
    </h3>

    <div class="task-card__meta">
      <TaskPriority :priority="task.priority" icon-only />
      <TaskDueDate v-if="task.dueDate && task.status !== 'done'" :due-date="task.dueDate" />
      <span class="task-card__spacer" />
      <span v-if="task.storyPoints" class="task-card__points" :title="`${task.storyPoints} story points`">
        {{ task.storyPoints }}<span class="visually-hidden"> story points</span>
      </span>
      <BaseAvatar :user="assignee" :size="22" />
    </div>
  </article>
</template>

<style scoped>
.task-card {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
  transition:
    border-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease,
    opacity var(--duration-fast) ease;
}

.task-card:hover {
  border-color: var(--color-border-strong);
  box-shadow: var(--shadow-sm);
}

.task-card.is-movable {
  cursor: grab;
}

.task-card.is-movable:active {
  cursor: grabbing;
}

.task-card:has(.task-card__link:focus-visible) {
  outline: 2px solid var(--color-focus-ring);
  outline-offset: 2px;
}

.task-card.is-dragging {
  opacity: 0.45;
}

.task-card__top {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.task-card__project {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
  margin-left: auto;
  overflow: hidden;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.task-card__project-dot {
  width: 8px;
  height: 8px;
  flex-shrink: 0;
  border-radius: 2px;
}

.task-card__title {
  font-size: var(--text-base);
  font-weight: var(--weight-medium);
  line-height: 1.4;
}

.task-card__link {
  color: var(--color-text);
  text-decoration: none;
  overflow-wrap: anywhere;
}

.task-card__link:hover {
  text-decoration: none;
}

.task-card__link:focus-visible {
  outline: none;
}

/* Makes the whole card clickable */
.task-card__link::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: inherit;
}

.task-card__meta {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 22px;
}

.task-card__spacer {
  flex: 1;
}

.task-card__points {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 22px;
  height: 20px;
  padding: 0 6px;
  border-radius: var(--radius-full);
  background: var(--color-gray-100);
  color: var(--color-gray-700);
  font-size: 11px;
  font-weight: var(--weight-semibold);
}
</style>
