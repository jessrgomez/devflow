<script setup>
/*
 * Search, filters and sorting for the bug list. The values live in the URL
 * (see utils/bugList.js); this component only shows them and reports changes.
 */
import { onBeforeUnmount, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import { BUG_SEVERITIES, BUG_SORTS, BUG_STATUSES } from '@/constants/bugMeta.js'
import { TASK_PRIORITIES } from '@/constants/taskMeta.js'
import { UNASSIGNED } from '@/utils/bugList.js'

const SEARCH_DELAY_MS = 300

const props = defineProps({
  /** { q, status, severity, priority, assignee, sort } */
  filters: { type: Object, required: true },
  /** People to filter by: [{ id, name }] */
  people: { type: Array, default: () => [] },
  activeFilterCount: { type: Number, default: 0 },
  disabled: { type: Boolean, default: false },
})

const emit = defineEmits(['change', 'clear'])

// Search updates the URL after a short pause instead of on every keystroke.
const searchText = ref(props.filters.q ?? '')
let searchTimer = null

watch(
  () => props.filters.q,
  (q) => {
    if ((q ?? '') !== searchText.value.trim()) searchText.value = q ?? ''
  },
)

watch(searchText, (text) => {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    if (text.trim() !== (props.filters.q ?? '')) emit('change', { q: text.trim() })
  }, SEARCH_DELAY_MS)
})

onBeforeUnmount(() => clearTimeout(searchTimer))

function select(name, event) {
  emit('change', { [name]: event.target.value })
}
</script>

<template>
  <div class="bug-filters" role="search" aria-label="Filter bugs">
    <div class="bug-filters__search">
      <AppIcon name="search" :size="16" class="bug-filters__search-icon" />
      <input
        v-model="searchText"
        type="search"
        class="form-control"
        placeholder="Search by ID, title or description"
        aria-label="Search bugs by ID, title or description"
        maxlength="100"
        :disabled="disabled"
      />
    </div>

    <select
      class="form-control"
      :class="{ 'is-active': filters.status }"
      aria-label="Filter by status"
      :value="filters.status"
      :disabled="disabled"
      @change="select('status', $event)"
    >
      <option value="">Any status</option>
      <option v-for="status in BUG_STATUSES" :key="status.key" :value="status.key">{{ status.label }}</option>
    </select>

    <select
      class="form-control"
      :class="{ 'is-active': filters.severity }"
      aria-label="Filter by severity"
      :value="filters.severity"
      :disabled="disabled"
      @change="select('severity', $event)"
    >
      <option value="">Any severity</option>
      <option v-for="severity in BUG_SEVERITIES" :key="severity.key" :value="severity.key">
        {{ severity.label }}
      </option>
    </select>

    <select
      class="form-control"
      :class="{ 'is-active': filters.priority }"
      aria-label="Filter by priority"
      :value="filters.priority"
      :disabled="disabled"
      @change="select('priority', $event)"
    >
      <option value="">Any priority</option>
      <option v-for="priority in TASK_PRIORITIES" :key="priority.key" :value="priority.key">
        {{ priority.label }}
      </option>
    </select>

    <select
      class="form-control"
      :class="{ 'is-active': filters.assignee }"
      aria-label="Filter by assignee"
      :value="filters.assignee"
      :disabled="disabled"
      @change="select('assignee', $event)"
    >
      <option value="">Anyone</option>
      <option :value="UNASSIGNED">Unassigned</option>
      <option v-for="person in people" :key="person.id" :value="person.id">{{ person.name }}</option>
    </select>

    <select
      class="form-control"
      aria-label="Sort bugs"
      :value="filters.sort"
      :disabled="disabled"
      @change="select('sort', $event)"
    >
      <option v-for="sort in BUG_SORTS" :key="sort.key" :value="sort.key">{{ sort.label }}</option>
    </select>

    <button
      type="button"
      class="btn btn--ghost btn--sm bug-filters__clear"
      :disabled="disabled || activeFilterCount === 0"
      @click="emit('clear')"
    >
      Clear filters
    </button>
  </div>
</template>

<style scoped>
.bug-filters {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}

.bug-filters__search {
  position: relative;
  grid-column: 1 / -1;
}

.bug-filters__search .form-control {
  padding-left: 36px;
}

.bug-filters__search-icon {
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

.bug-filters__clear {
  grid-column: 1 / -1;
  justify-self: end;
}

/* Sized by the page's width (the page is the container), not the window's. */
@container (min-width: 560px) {
  .bug-filters {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@container (min-width: 1040px) {
  .bug-filters {
    grid-template-columns: minmax(220px, 2fr) repeat(5, minmax(0, 1fr)) auto;
    align-items: center;
  }

  .bug-filters__search,
  .bug-filters__clear {
    grid-column: auto;
  }
}
</style>
