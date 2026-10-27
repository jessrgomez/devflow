<script setup>
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import { describeDueDate } from '@/utils/dates.js'

const props = defineProps({
  /** "YYYY-MM-DD" or null */
  dueDate: { type: String, default: null },
})

const due = computed(() => describeDueDate(props.dueDate))
</script>

<template>
  <span class="due-date" :class="`due-date--${due.urgency}`">
    <AppIcon :name="due.urgency === 'overdue' ? 'alert' : 'calendar'" :size="13" />
    {{ due.label }}
  </span>
</template>

<style scoped>
.due-date {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
  white-space: nowrap;
}

.due-date--overdue {
  color: var(--tone-red-fg);
}

.due-date--today {
  color: var(--tone-orange-fg);
}

.due-date--soon {
  color: var(--color-text-secondary);
}
</style>
