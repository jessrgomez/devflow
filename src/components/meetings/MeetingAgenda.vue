<script setup>
/*
 * A meeting's agenda on its card: "Agenda · 4 items · 55 min", opening to the items in order
 * (number, title, minutes when given, details). Open from the start for the meeting you opened
 * (?meeting=<id>). With no items: nothing, or "No agenda yet." where the meeting is shown on its own.
 */
import AppIcon from '@/components/base/AppIcon.vue'
import { agendaSummary, formatDuration } from '@/utils/meetings.js'

defineProps({
  meeting: { type: Object, required: true },
  /** Open from the start. */
  open: { type: Boolean, default: false },
  /** Say "No agenda yet." when there are no items (else show nothing). */
  showEmpty: { type: Boolean, default: false },
})
</script>

<template>
  <details v-if="meeting.agendaItems?.length" class="meeting-agenda" :open="open">
    <summary class="meeting-agenda__summary">
      <AppIcon name="chevron-down" :size="14" class="meeting-agenda__chevron" />
      Agenda · {{ agendaSummary(meeting) }}
    </summary>
    <ol class="meeting-agenda__list">
      <li v-for="(item, index) in meeting.agendaItems" :key="index" class="meeting-agenda__item">
        <span class="meeting-agenda__number" aria-hidden="true">{{ index + 1 }}</span>
        <div class="meeting-agenda__text">
          <p class="meeting-agenda__title">
            <span>{{ item.title }}</span>
            <span v-if="item.durationMinutes" class="meeting-agenda__minutes">
              {{ formatDuration(item.durationMinutes) }}
            </span>
          </p>
          <p v-if="item.description" class="meeting-agenda__description">{{ item.description }}</p>
        </div>
      </li>
    </ol>
  </details>
  <p v-else-if="showEmpty" class="meeting-agenda__empty">No agenda yet.</p>
</template>

<style scoped>
.meeting-agenda {
  margin-top: var(--space-1);
  font-size: var(--text-sm);
}

.meeting-agenda__summary {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  min-height: 32px;
  color: var(--color-text-secondary);
  font-weight: var(--weight-medium);
  cursor: pointer;
  list-style: none;
}

.meeting-agenda__summary::-webkit-details-marker {
  display: none;
}

.meeting-agenda__chevron {
  transform: rotate(-90deg);
}

.meeting-agenda[open] .meeting-agenda__chevron {
  transform: none;
}

.meeting-agenda__list {
  display: grid;
  gap: var(--space-2);
  margin: var(--space-1) 0 0;
  padding: 0;
  list-style: none;
}

.meeting-agenda__item {
  display: flex;
  gap: var(--space-2);
  min-width: 0;
}

.meeting-agenda__number {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: var(--color-bg-subtle);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
}

.meeting-agenda__text {
  min-width: 0;
}

.meeting-agenda__title {
  display: flex;
  flex-wrap: wrap;
  gap: 0 var(--space-2);
  color: var(--color-text);
  font-weight: var(--weight-medium);
  overflow-wrap: anywhere;
}

.meeting-agenda__minutes {
  color: var(--color-text-muted);
  font-weight: var(--weight-regular);
}

.meeting-agenda__description {
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.meeting-agenda__empty {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}
</style>
