<script setup>
/*
 * Search + suite + result filters for the QA Center. Values live in the URL
 * (see useTaskFilters); this component only shows them and reports changes.
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import { RESULT_FILTERS } from '@/constants/qaMeta.js'

const SEARCH_DELAY_MS = 250

const props = defineProps({
  /** { q, suite, result }, already checked against the known values */
  filters: { type: Object, required: true },
  suites: { type: Array, default: () => [] },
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

const resultText = computed(() => {
  const noun = props.totalCount === 1 ? 'test case' : 'test cases'
  if (props.activeFilterCount === 0) return `${props.totalCount} ${noun}`
  return `Showing ${props.resultCount} of ${props.totalCount} ${noun}`
})
</script>

<template>
  <div class="case-filters" role="search" aria-label="Filter test cases">
    <div class="case-filters__search">
      <AppIcon name="search" :size="16" class="case-filters__search-icon" />
      <input
        v-model="searchText"
        type="search"
        class="form-control"
        placeholder="Search by title or ID"
        aria-label="Search test cases by title or ID"
        :disabled="disabled"
      />
    </div>

    <select
      class="form-control"
      :class="{ 'is-active': filters.suite }"
      aria-label="Filter by suite"
      :value="filters.suite"
      :disabled="disabled"
      @change="emit('change', 'suite', $event.target.value)"
    >
      <option value="">All suites</option>
      <option v-for="suite in suites" :key="suite" :value="suite">{{ suite }}</option>
    </select>

    <select
      class="form-control"
      :class="{ 'is-active': filters.result }"
      aria-label="Filter by last result"
      :value="filters.result"
      :disabled="disabled"
      @change="emit('change', 'result', $event.target.value)"
    >
      <option value="">Any result</option>
      <option v-for="option in RESULT_FILTERS" :key="option.key" :value="option.key">{{ option.label }}</option>
    </select>

    <div class="case-filters__summary">
      <p class="case-filters__count" aria-live="polite">{{ resultText }}</p>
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
.case-filters {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}

.case-filters__search {
  position: relative;
  grid-column: 1 / -1;
}

.case-filters__search .form-control {
  padding-left: 36px;
}

.case-filters__search-icon {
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

.case-filters__summary {
  display: flex;
  grid-column: 1 / -1;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.case-filters__count {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

@media (min-width: 900px) {
  .case-filters {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
  }

  .case-filters__search {
    flex: 1 1 260px;
    max-width: 360px;
  }

  .case-filters > select {
    width: auto;
    min-width: 170px;
  }

  .case-filters__summary {
    flex: 1 1 auto;
    justify-content: flex-end;
  }
}
</style>
