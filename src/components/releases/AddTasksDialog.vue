<script setup>
/*
 * Pick tasks to plan into a release. Lists the project's tasks that aren't in
 * it yet and haven't shipped elsewhere; a task in another planned release moves
 * here (the list says so). `submit` receives the chosen tasks and throws on failure.
 */
import { computed, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import TaskStatusBadge from '@/components/tasks/TaskStatusBadge.vue'
import TaskTypeIcon from '@/components/tasks/TaskTypeIcon.vue'
import { releaseLabel } from '@/utils/releaseMetrics.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  release: { type: Object, required: true },
  /** The project's tasks and releases. */
  tasks: { type: Array, required: true },
  releases: { type: Array, required: true },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const query = ref('')
const selectedIds = ref([])
const saving = ref(false)
const saveError = ref('')

watch(
  () => props.open,
  (open) => {
    if (!open) return
    query.value = ''
    selectedIds.value = []
    saveError.value = ''
  },
)

const releasesById = computed(() => Object.fromEntries(props.releases.map((release) => [release.id, release])))

const candidates = computed(() => {
  const needle = query.value.trim().toLowerCase()
  return props.tasks
    .filter((task) => task.releaseId !== props.release.id)
    .filter((task) => releasesById.value[task.releaseId]?.status !== 'released')
    .filter((task) => !needle || `${task.key} ${task.title}`.toLowerCase().includes(needle))
    .sort((a, b) => (a.status === 'done') - (b.status === 'done') || b.key.localeCompare(a.key, undefined, { numeric: true }))
})

const otherReleaseOf = (task) => (task.releaseId ? releasesById.value[task.releaseId] : null)

async function handleSubmit() {
  if (!selectedIds.value.length) {
    saveError.value = 'Choose at least one task.'
    return
  }
  saving.value = true
  saveError.value = ''
  try {
    await props.submit(props.tasks.filter((task) => selectedIds.value.includes(task.id)))
    emit('close')
  } catch (err) {
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <BaseDialog
    :open="open"
    :title="`Add tasks to ${releaseLabel(release)}`"
    size="lg"
    :before-close="() => !saving"
    @close="emit('close')"
  >
    <form id="add-tasks-form" novalidate @submit.prevent="handleSubmit">
      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <label for="add-tasks-search" class="visually-hidden">Search tasks</label>
      <input
        id="add-tasks-search"
        v-model="query"
        class="form-control"
        type="search"
        placeholder="Search by title or ID"
        autocomplete="off"
      />

      <fieldset class="form-fieldset add-tasks" :disabled="saving">
        <legend class="visually-hidden">Tasks to add</legend>
        <p v-if="candidates.length === 0" class="add-tasks__empty">
          {{ query ? 'No tasks match your search.' : 'Every task of this project is already planned.' }}
        </p>
        <label v-for="task in candidates" :key="task.id" class="add-task">
          <input v-model="selectedIds" type="checkbox" :value="task.id" />
          <TaskTypeIcon :type="task.type" />
          <span class="add-task__text">
            <span class="task-key">{{ task.key }}</span>
            {{ task.title }}
            <span v-if="otherReleaseOf(task)" class="add-task__moves">
              moves from {{ releaseLabel(otherReleaseOf(task)) }}
            </span>
          </span>
          <TaskStatusBadge :status="task.status" />
        </label>
      </fieldset>
    </form>

    <template #footer>
      <span class="add-tasks__count" aria-live="polite">{{ selectedIds.length }} selected</span>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="emit('close')">Cancel</button>
      <button type="submit" form="add-tasks-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Adding…' : 'Add to release' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.add-tasks {
  display: grid;
  max-height: 50vh;
  margin-top: var(--space-3);
  overflow-y: auto;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.add-tasks__empty {
  padding: var(--space-4);
  color: var(--color-text-muted);
}

.add-task {
  display: grid;
  grid-template-columns: auto 16px 1fr auto;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-3);
  border-top: 1px solid var(--color-border);
  cursor: pointer;
}

.add-task:first-of-type {
  border-top: 0;
}

.add-task:hover {
  background: var(--color-bg-hover);
}

.add-task__text {
  min-width: 0;
}

.add-task__moves {
  margin-left: var(--space-1);
  color: var(--tone-amber-fg);
  font-size: var(--text-xs);
}

.add-tasks__count {
  margin-right: auto;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}
</style>
