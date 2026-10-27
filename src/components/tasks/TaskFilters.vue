<script setup>
/*
 * Search + dropdown filters for a board. Values live in the URL (see
 * useTaskFilters); this component only shows them and reports changes.
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import { TASK_PRIORITIES, TASK_TYPES } from '@/constants/taskMeta.js'

const SEARCH_DELAY_MS = 250

const props = defineProps({
  filters: { type: Object, required: true },
  /** [{ value, label }] or null to hide the assignee filter */
  assigneeOptions: { type: Array, default: null },
  /** [{ value, label }] or null to hide the project filter */
  projectOptions: { type: Array, default: null },
  activeFilterCount: { type: Number, default: 0 },
  resultCount: { type: Number, default: 0 },
  totalCount: { type: Number, default: 0 },
  disabled: { type: Boolean, default: false },
})

const emit = defineEmits(['change', 'clear'])

// Search updates the URL after a short pause instead of on every keystroke.
const searchText = ref(props.filters.q ?? '')
let searchTimer = null

watch(
  () => props.filters.q,
  (q) => {
    if ((q ?? '') !== searchText.value) searchText.value = q ?? ''
  },
)

watch(searchText, (text) => {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => emit('change', 'q', text), SEARCH_DELAY_MS)
})

onBeforeUnmount(() => clearTimeout(searchTimer))

/** A value from the URL that isn't one of the options shows as "any". */
function selectedValue(key, options) {
  const value = props.filters[key] ?? ''
  return options.some((option) => option.value === value) ? value : ''
}

const priorityOptions = TASK_PRIORITIES.map((item) => ({ value: item.key, label: item.label }))
const typeOptions = TASK_TYPES.map((item) => ({ value: item.key, label: item.label }))

const resultText = computed(() => {
  const noun = props.totalCount === 1 ? 'task' : 'tasks'
  if (props.activeFilterCount === 0) return `${props.totalCount} ${noun}`
  return `Showing ${props.resultCount} of ${props.totalCount} ${noun}`
})
</script>

<template>
  <div class="task-filters" role="search" aria-label="Filter tasks">
    <div class="task-filters__search">
      <AppIcon name="search" :size="16" class="task-filters__search-icon" />
      <input
        v-model="searchText"
        type="search"
        class="form-control"
        placeholder="Search by title or ID"
        aria-label="Search tasks by title or ID"
        :disabled="disabled"
      />
    </div>

    <select
      v-if="projectOptions"
      class="form-control"
      :class="{ 'is-active': filters.project }"
      aria-label="Filter by project"
      :value="selectedValue('project', projectOptions)"
      :disabled="disabled"
      @change="emit('change', 'project', $event.target.value)"
    >
      <option value="">All projects</option>
      <option v-for="option in projectOptions" :key="option.value" :value="option.value">
        {{ option.label }}
      </option>
    </select>

    <select
      v-if="assigneeOptions"
      class="form-control"
      :class="{ 'is-active': filters.assignee }"
      aria-label="Filter by assignee"
      :value="selectedValue('assignee', assigneeOptions)"
      :disabled="disabled"
      @change="emit('change', 'assignee', $event.target.value)"
    >
      <option value="">Anyone</option>
      <option v-for="option in assigneeOptions" :key="option.value" :value="option.value">
        {{ option.label }}
      </option>
    </select>

    <select
      class="form-control"
      :class="{ 'is-active': filters.priority }"
      aria-label="Filter by priority"
      :value="selectedValue('priority', priorityOptions)"
      :disabled="disabled"
      @change="emit('change', 'priority', $event.target.value)"
    >
      <option value="">Any priority</option>
      <option v-for="option in priorityOptions" :key="option.value" :value="option.value">
        {{ option.label }}
      </option>
    </select>

    <select
      class="form-control"
      :class="{ 'is-active': filters.type }"
      aria-label="Filter by type"
      :value="selectedValue('type', typeOptions)"
      :disabled="disabled"
      @change="emit('change', 'type', $event.target.value)"
    >
      <option value="">Any type</option>
      <option v-for="option in typeOptions" :key="option.value" :value="option.value">
        {{ option.label }}
      </option>
    </select>

    <div class="task-filters__summary">
      <p class="task-filters__count" aria-live="polite">{{ resultText }}</p>
      <button
        type="button"
        class="btn btn--ghost btn--sm"
        :disabled="disabled || activeFilterCount === 0"
        @click="emit('clear')"
      >
        Clear filters
      </button>
    </div>
  </div>
</template>

<style scoped>
.task-filters {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}

.task-filters__search {
  position: relative;
  grid-column: 1 / -1;
}

.task-filters__search .form-control {
  padding-left: 36px;
}

.task-filters__search-icon {
  position: absolute;
  top: 50%;
  left: 12px;
  color: var(--color-text-muted);
  transform: translateY(-50%);
  pointer-events: none;
}

.form-control.is-active {
  border-color: var(--color-primary-500);
  background-color: var(--color-primary-50);
}

.task-filters__summary {
  display: flex;
  grid-column: 1 / -1;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.task-filters__count {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

@media (min-width: 900px) {
  .task-filters {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
  }

  .task-filters__search {
    flex: 1 1 260px;
    max-width: 360px;
  }

  .task-filters > select {
    width: auto;
    min-width: 150px;
  }

  .task-filters__summary {
    flex: 1 1 auto;
    justify-content: flex-end;
  }
}
</style>
