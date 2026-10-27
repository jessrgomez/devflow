import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { TASK_PRIORITIES, TASK_TYPES } from '@/constants/taskMeta.js'

// Query values we can check without knowing the project (others are checked by the view).
const KNOWN_VALUES = {
  priority: TASK_PRIORITIES.map((item) => item.key),
  type: TASK_TYPES.map((item) => item.key),
}

function readQueryValue(raw, key) {
  const value = (Array.isArray(raw) ? raw[0] : raw) ?? ''
  if (KNOWN_VALUES[key] && !KNOWN_VALUES[key].includes(value)) return ''
  return String(value)
}

/**
 * Task filters stored in the URL query (?q=&assignee=&priority=&type=&project=),
 * so a filtered board can be bookmarked, shared and survives a reload.
 * Other query params (like ?task=) are left untouched.
 */
export function useTaskFilters(filterKeys) {
  const route = useRoute()
  const router = useRouter()

  const filters = computed(() =>
    Object.fromEntries(filterKeys.map((key) => [key, readQueryValue(route.query[key], key)])),
  )

  const activeFilterCount = computed(() => Object.values(filters.value).filter(Boolean).length)

  function setFilter(key, value) {
    router.replace({ query: { ...route.query, [key]: value || undefined } })
  }

  function clearFilters() {
    const query = { ...route.query }
    filterKeys.forEach((key) => delete query[key])
    router.replace({ query })
  }

  return { filters, activeFilterCount, setFilter, clearFilters }
}
