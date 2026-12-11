<script setup>
/*
 * The project's meeting templates (the Meetings page's Templates tab, for people who may schedule
 * meetings): each saved setup with its kind, what it's for, when it repeats, its length, who's invited
 * and its agenda, to schedule a meeting from, edit or delete. The parent owns the list (it also feeds
 * the schedule form's "Start from") and the dialogs; this lists them and asks for each action. Plain
 * text only. Not shown in demo mode (the parent decides). Offline (Android app) the parent passes the
 * list kept on the phone and canManage false: read-only, no actions.
 */
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { getMeetingTypeMeta } from '@/constants/meetingTypes.js'
import { TEMPLATES_MAX } from '@/utils/meetingTemplates.js'
import { formatDuration } from '@/utils/meetings.js'

defineProps({
  templates: { type: Array, default: () => [] },
  /** 'loading' | 'success' | 'error' */
  status: { type: String, default: 'loading' },
  error: { type: Object, default: null },
  canManage: { type: Boolean, default: false },
})

const emit = defineEmits(['create', 'schedule', 'edit', 'delete', 'retry'])

const REPEAT_LABELS = { none: 'Once', weekdays: 'Every weekday', weekly: 'Every week' }

function whenLabel(template) {
  const repeat = REPEAT_LABELS[template.repeat] ?? 'Once'
  const zone = template.timeZone.replaceAll('_', ' ')
  return template.startTime ? `${repeat} at ${template.startTime} (${zone})` : `${repeat} (${zone})`
}

function invitedLabel(template) {
  if (template.allMembers) return 'Everyone on the project'
  const count = template.attendeeIds.length
  return `${count} ${count === 1 ? 'person' : 'people'}`
}

function agendaLabel(template) {
  const count = template.agendaItems.length
  if (!count) return 'No agenda items'
  return `${count} agenda ${count === 1 ? 'item' : 'items'}`
}
</script>

<template>
  <section class="templates" aria-labelledby="templates-title">
    <div class="templates__header">
      <div>
        <h2 id="templates-title" class="templates__title">Meeting templates</h2>
        <p class="templates__intro">
          Saved meeting setups for this project. Schedule from one and only the date is left to choose; meetings
          keep no link to their template.
        </p>
      </div>
      <button
        v-if="canManage"
        type="button"
        class="btn btn--secondary btn--sm"
        :disabled="templates.length >= TEMPLATES_MAX"
        @click="emit('create')"
      >
        <AppIcon name="plus" :size="16" />
        New template
      </button>
    </div>

    <div v-if="status === 'loading'" class="templates__list" aria-busy="true" aria-label="Loading templates">
      <span v-for="n in 2" :key="n" class="skeleton" style="height: 96px; border-radius: 8px" />
    </div>
    <StateMessage
      v-else-if="status === 'error'"
      variant="error"
      title="Couldn’t load the templates"
      :description="error?.message"
      retryable
      @retry="emit('retry')"
    />
    <StateMessage
      v-else-if="!templates.length"
      icon="copy"
      title="No templates yet"
      :description="
        canManage
          ? 'Save a meeting you hold often as a template: from a meeting (Save as template) or here.'
          : 'Templates the team saves are listed here.'
      "
    />
    <ul v-else role="list" class="templates__list">
      <li v-for="template in templates" :key="template.id" class="template-card">
        <div class="template-card__body">
          <p class="template-card__name">
            {{ template.name }}
            <BaseBadge v-if="template.meetingType !== 'general'" :tone="getMeetingTypeMeta(template.meetingType).tone">
              {{ getMeetingTypeMeta(template.meetingType).label }}
            </BaseBadge>
          </p>
          <p v-if="template.purpose" class="template-card__purpose">{{ template.purpose }}</p>
          <p class="template-card__meta">
            “{{ template.title }}” · {{ whenLabel(template) }} · {{ formatDuration(template.durationMinutes) }} ·
            {{ invitedLabel(template) }} · {{ agendaLabel(template) }}
          </p>
        </div>
        <div v-if="canManage" class="template-card__actions">
          <button
            type="button"
            class="btn btn--primary btn--sm"
            :aria-label="`Schedule a meeting from ${template.name}`"
            @click="emit('schedule', template)"
          >
            <AppIcon name="calendar" :size="16" />
            Schedule
          </button>
          <button
            type="button"
            class="btn btn--ghost btn--sm"
            :aria-label="`Edit the template ${template.name}`"
            @click="emit('edit', template)"
          >
            <AppIcon name="pencil" :size="16" />
            Edit
          </button>
          <button
            type="button"
            class="btn btn--ghost btn--sm"
            :aria-label="`Delete the template ${template.name}`"
            @click="emit('delete', template)"
          >
            <AppIcon name="trash" :size="16" />
            Delete
          </button>
        </div>
      </li>
    </ul>
    <p v-if="canManage && templates.length >= TEMPLATES_MAX" class="templates__limit">
      A project keeps up to {{ TEMPLATES_MAX }} templates. Delete one you no longer use to add another.
    </p>
  </section>
</template>

<style scoped>
.templates {
  display: grid;
  gap: var(--space-4);
}

.templates__header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
}

.templates__title {
  font-size: var(--text-md);
}

.templates__intro,
.templates__limit {
  margin-top: var(--space-1);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.templates__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.template-card {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3) var(--space-4);
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
}

.template-card__body {
  display: grid;
  flex: 1 1 320px;
  gap: var(--space-1);
  min-width: 0;
}

.template-card__name {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  font-weight: var(--weight-semibold);
  overflow-wrap: anywhere;
}

.template-card__purpose {
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.template-card__meta {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.template-card__actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}
</style>
