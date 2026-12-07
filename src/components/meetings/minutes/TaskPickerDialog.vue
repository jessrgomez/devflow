<script setup>
/*
 * Pick one existing task, story or bug of the meeting's project to track an action item (the project's
 * task list, as the board shows it to this person: bugs only for people who see Issues & Bugs).
 * Nothing is created or changed: the choice is linked when the minutes are saved.
 */
import { computed, nextTick, ref, watch } from 'vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import TaskTypeIcon from '@/components/tasks/TaskTypeIcon.vue'
import { fetchProjectTasks } from '@/services/taskService.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  project: { type: Object, required: true },
  /** Already linked by another item of these minutes. */
  linkedIds: { type: Array, default: () => [] },
})

const emit = defineEmits(['close', 'pick'])

const tasks = ref([])
const status = ref('idle')
const error = ref('')
const query = ref('')

async function load() {
  status.value = 'loading'
  try {
    tasks.value = await fetchProjectTasks(props.project.id)
    status.value = 'success'
  } catch (err) {
    error.value = err.message
    status.value = 'error'
  }
}

watch(
  () => props.open,
  async (open) => {
    if (open) {
      query.value = ''
      load() // fresh each time: a task created meanwhile is there
      await nextTick()
      document.getElementById('task-picker-search')?.focus()
    }
  },
  { immediate: true },
)

const matching = computed(() => {
  const words = query.value.trim().toLowerCase()
  return tasks.value.filter(
    (task) => !words || task.key.toLowerCase().includes(words) || task.title.toLowerCase().includes(words),
  )
})
const shown = computed(() => matching.value.slice(0, 50))

function pick(task) {
  emit('pick', task)
  emit('close')
}
</script>

<template>
  <BaseDialog :open="open" title="Link a task" size="md" @close="emit('close')">
    <label class="visually-hidden" for="task-picker-search">Search tasks</label>
    <input
      id="task-picker-search"
      v-model="query"
      class="form-control"
      type="search"
      placeholder="Search by key or title"
      autocomplete="off"
    />
    <div v-if="status === 'loading'" class="task-picker__list" aria-busy="true">
      <span v-for="n in 3" :key="n" class="skeleton" style="height: 40px; border-radius: 8px" />
    </div>
    <StateMessage v-else-if="status === 'error'" variant="error" compact title="Couldn’t load the tasks" :description="error" retryable @retry="load" />
    <p v-else-if="!shown.length" class="task-picker__empty">No tasks match.</p>
    <p v-if="matching.length > shown.length" class="task-picker__empty">
      Showing {{ shown.length }} of {{ matching.length }}. Search by key or title to find others.
    </p>
    <ul v-else class="task-picker__list">
      <li v-for="task in shown" :key="task.id">
        <button type="button" class="task-picker__option" :disabled="linkedIds.includes(task.id)" @click="pick(task)">
          <TaskTypeIcon :type="task.type" :size="16" />
          <span class="task-picker__key">{{ task.key }}</span>
          <span class="task-picker__title">{{ task.title }}</span>
          <span v-if="linkedIds.includes(task.id)" class="task-picker__note">already linked</span>
        </button>
      </li>
    </ul>
  </BaseDialog>
</template>

<style scoped>
.task-picker__list {
  display: grid;
  gap: var(--space-1);
  max-height: 50vh;
  margin: var(--space-3) 0 0;
  padding: 0;
  overflow-y: auto;
  list-style: none;
}

.task-picker__empty {
  margin-top: var(--space-3);
  color: var(--color-text-muted);
}

.task-picker__option {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  min-height: 44px;
  padding: var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  color: var(--color-text);
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.task-picker__option:hover:not(:disabled) {
  border-color: var(--color-primary-500);
}

.task-picker__option:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.task-picker__key {
  flex-shrink: 0;
  color: var(--color-text-secondary);
  font-weight: var(--weight-semibold);
}

.task-picker__title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.task-picker__note {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}
</style>
