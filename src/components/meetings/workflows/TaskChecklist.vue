<script setup>
/*
 * Pick existing tasks (a standup's completed or planned work): a search box and a short scrolling
 * list of checkboxes, the chosen ones first. Only tasks that exist on the server; at most `max`.
 * Each shows its key, title and the task's own status.
 */
import { computed, ref } from 'vue'
import TaskStatusBadge from '@/components/tasks/TaskStatusBadge.vue'

const props = defineProps({
  id: { type: String, required: true },
  label: { type: String, required: true },
  tasks: { type: Array, default: () => [] },
  max: { type: Number, default: 20 },
  /** The signed-in user's id: their tasks are marked "Yours". */
  userId: { type: String, default: null },
})

const selected = defineModel({ type: Array, default: () => [] })
const query = ref('')

const SHOWN = 30
const matches = computed(() => {
  const text = query.value.trim().toLowerCase()
  return props.tasks.filter(
    (task) =>
      !selected.value.includes(task.id) &&
      (!text || task.key?.toLowerCase().includes(text) || task.title.toLowerCase().includes(text)),
  )
})
const visible = computed(() => [
  ...props.tasks.filter((task) => selected.value.includes(task.id)),
  ...matches.value.slice(0, SHOWN),
])
const full = computed(() => selected.value.length >= props.max)

function toggle(taskId, checked) {
  selected.value = checked ? [...selected.value, taskId] : selected.value.filter((id) => id !== taskId)
}
</script>

<template>
  <fieldset class="task-checklist">
    <legend class="task-checklist__legend">{{ label }}</legend>
    <input
      :id="`${id}-search`"
      v-model="query"
      class="form-control task-checklist__search"
      type="search"
      autocomplete="off"
      :placeholder="`Search ${tasks.length} tasks by key or title`"
      :aria-label="`Search tasks for “${label}”`"
    />
    <p v-if="!tasks.length" class="task-checklist__empty">No tasks in this project yet.</p>
    <ul v-else class="task-checklist__list">
      <li v-for="task in visible" :key="task.id">
        <label class="task-checklist__item">
          <input
            type="checkbox"
            :checked="selected.includes(task.id)"
            :disabled="full && !selected.includes(task.id)"
            @change="toggle(task.id, $event.target.checked)"
          />
          <span class="task-checklist__key">{{ task.key }}</span>
          <span class="task-checklist__title">{{ task.title }}</span>
          <span v-if="task.assigneeId && task.assigneeId === userId" class="task-checklist__mine">Yours</span>
          <TaskStatusBadge :status="task.status" />
        </label>
      </li>
      <li v-if="!visible.length" class="task-checklist__empty">No task matches “{{ query }}”.</li>
      <li v-if="matches.length > SHOWN" class="task-checklist__empty">
        Showing {{ SHOWN }} of {{ matches.length }}: search to narrow them down.
      </li>
    </ul>
    <p class="task-checklist__count" aria-live="polite">
      {{ selected.length }} chosen<template v-if="full"> (at most {{ max }})</template>
    </p>
  </fieldset>
</template>

<style scoped>
.task-checklist {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
  margin: 0;
  padding: 0;
  border: 0;
}

.task-checklist__legend {
  margin-bottom: var(--space-1);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.task-checklist__list {
  max-height: 200px;
  margin: 0;
  padding: var(--space-1);
  overflow-y: auto;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  list-style: none;
}

.task-checklist__item {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-2);
  min-height: 40px;
  padding: var(--space-1) var(--space-2);
  border-radius: var(--radius-sm);
  font-size: var(--text-sm);
  cursor: pointer;
}

.task-checklist__item:hover {
  background: var(--color-bg-subtle);
}

.task-checklist__key {
  color: var(--color-text-secondary);
  font-weight: var(--weight-medium);
  white-space: nowrap;
}

.task-checklist__title {
  flex: 1 1 140px;
  min-width: 0;
  overflow-wrap: anywhere;
}

.task-checklist__mine {
  color: var(--tone-blue-fg);
  font-size: var(--text-xs);
}

.task-checklist__empty,
.task-checklist__count {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.task-checklist__empty {
  padding: var(--space-2);
}
</style>
