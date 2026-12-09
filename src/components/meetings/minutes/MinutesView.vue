<script setup>
/*
 * Minutes as read: the meeting's information, each section, the action items with their progress now
 * (a linked task's own status; the owner or a writer may change an unlinked item's status, which needs
 * no new revision), and the next meeting. Plain text only (never HTML). Published decisions link to their
 * entry in the project's Decision Log.
 */
import { computed } from 'vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import { getMeetingTypeMeta } from '@/constants/meetingTypes.js'
import { ITEM_PRIORITIES, ITEM_STATUSES, itemProgress, minutesDateLabel } from '@/utils/meetingMinutes.js'

const props = defineProps({
  content: { type: Object, required: true },
  usersById: { type: Object, default: () => ({}) },
  projectKey: { type: String, required: true },
  /** The published items' progress [{ id, status, canUpdate }] (empty for a draft or an old revision). */
  progress: { type: Array, default: () => [] },
  /** Linked tasks the viewer can see, by id. */
  tasks: { type: Object, default: () => ({}) },
  /** Ids of items whose status is being saved. */
  updating: { type: Array, default: () => [] },
  /** The Decision Log number of each decision, in order (null: not in the log); empty to show no links. */
  decisionNumbers: { type: Array, default: () => [] },
  /** The sections' heading level: h4 on the page (under the section's h3), h3 in a dialog. */
  headingTag: { type: String, default: 'h4' },
})

const emit = defineEmits(['update-item'])

const progressById = computed(() => Object.fromEntries(props.progress.map((item) => [item.id, item])))
const person = (id) => (id ? props.usersById[id] ?? null : null)
const nameOf = (id) => person(id)?.name ?? (id ? 'A former member' : 'Unassigned')
const priorityLabel = (value) => ITEM_PRIORITIES.find((option) => option.value === value)?.label ?? value
const when = computed(() => {
  const c = props.content
  const time = c.startTime ? ` · ${c.startTime}${c.endTime ? `–${c.endTime}` : ''}` : ''
  return `${minutesDateLabel(c.date)}${time}${c.timeZone ? ` (${c.timeZone})` : ''}`
})
const next = computed(() => {
  const c = props.content
  const parts = []
  if (c.nextMeetingDate) parts.push(`${minutesDateLabel(c.nextMeetingDate)}${c.nextMeetingTime ? ` · ${c.nextMeetingTime}` : ''}`)
  if (c.nextMeetingNote) parts.push(c.nextMeetingNote)
  return parts.join(' — ')
})
const lists = computed(() =>
  [
    ['Discussion points', props.content.discussion, false],
    ['Important observations', props.content.observations, false],
    ['Decisions made', props.content.decisions, true],
  ].filter(([, entries]) => entries?.length),
)
/** The Decision Log entry of the decision at this position, as a link (or null). */
function decisionLink(index) {
  const number = props.decisionNumbers[index]
  return number ? { name: 'meetings', params: { projectKey: props.projectKey }, query: { tab: 'decisions', decision: String(number) } } : null
}
const canUpdate = (item) => !item.taskId && Boolean(progressById.value[item.id]?.canUpdate)
</script>

<template>
  <div class="minutes-view">
    <dl class="minutes-view__info">
      <div>
        <dt>Date and time</dt>
        <dd>{{ when }}</dd>
      </div>
      <div>
        <dt>Kind of meeting</dt>
        <dd>{{ getMeetingTypeMeta(content.meetingType).label }}</dd>
      </div>
      <div>
        <dt>Organizer</dt>
        <dd>{{ content.organizerId ? nameOf(content.organizerId) : 'Not recorded' }}</dd>
      </div>
      <div>
        <dt>Attendees</dt>
        <dd>
          <span v-if="!content.attendeeIds.length">Not recorded</span>
          <span v-for="id in content.attendeeIds" v-else :key="id" class="minutes-view__person">
            <BaseAvatar :user="person(id)" :size="18" decorative />
            {{ nameOf(id) }}
          </span>
        </dd>
      </div>
    </dl>

    <section v-if="content.objectives" class="minutes-view__section">
      <component :is="headingTag" class="minutes-view__heading">Objectives</component>
      <p class="minutes-view__text">{{ content.objectives }}</p>
    </section>

    <section v-if="content.agenda.length" class="minutes-view__section">
      <component :is="headingTag" class="minutes-view__heading">Agenda</component>
      <ol class="minutes-view__agenda">
        <li v-for="(topic, index) in content.agenda" :key="index">
          <strong>{{ topic.title }}</strong>
          <p v-if="topic.notes" class="minutes-view__text minutes-view__muted">{{ topic.notes }}</p>
        </li>
      </ol>
    </section>

    <section v-for="[title, entries, areDecisions] in lists" :key="title" class="minutes-view__section">
      <component :is="headingTag" class="minutes-view__heading">{{ title }}</component>
      <ul class="minutes-view__list">
        <li v-for="(entry, index) in entries" :key="index" class="minutes-view__text">
          {{ entry }}
          <RouterLink
            v-if="areDecisions && decisionLink(index)"
            :to="decisionLink(index)"
            class="minutes-view__decision-link"
            :aria-label="`Decision #${decisionNumbers[index]} in the Decision Log`"
          >
            #{{ decisionNumbers[index] }}
          </RouterLink>
        </li>
      </ul>
    </section>

    <section v-if="content.actionItems.length" class="minutes-view__section">
      <component :is="headingTag" class="minutes-view__heading">Action items ({{ content.actionItems.length }})</component>
      <ul class="minutes-view__items">
        <li v-for="item in content.actionItems" :key="item.id" class="minutes-item">
          <div class="minutes-item__main">
            <p class="minutes-item__title">{{ item.title }}</p>
            <p v-if="item.description" class="minutes-view__text minutes-view__muted">{{ item.description }}</p>
            <p class="minutes-item__meta">
              <span class="minutes-view__person">
                <BaseAvatar :user="person(item.ownerId)" :size="18" decorative />
                {{ nameOf(item.ownerId) }}
              </span>
              <span v-if="item.dueDate">Due {{ minutesDateLabel(item.dueDate) }}</span>
              <span>{{ priorityLabel(item.priority) }} priority</span>
              <TaskKeyLink
                v-if="item.taskId && tasks[item.taskId]"
                :task="{ key: tasks[item.taskId].key, type: tasks[item.taskId].type }"
                :project-key="projectKey"
              />
              <span v-else-if="item.taskId" class="minutes-view__muted">Tracked in a task you can’t see</span>
            </p>
          </div>
          <div class="minutes-item__status">
            <template v-if="canUpdate(item)">
              <label class="visually-hidden" :for="`item-status-${item.id}`">Status of {{ item.title }}</label>
              <select
                :id="`item-status-${item.id}`"
                class="form-control minutes-item__select"
                :value="itemProgress(item, progressById, tasks).status"
                :disabled="updating.includes(item.id)"
                @change="emit('update-item', item, $event.target.value)"
              >
                <option v-for="option in ITEM_STATUSES" :key="option.value" :value="option.value">{{ option.label }}</option>
              </select>
            </template>
            <BaseBadge v-else :tone="itemProgress(item, progressById, tasks).status === 'done' ? 'teal' : 'neutral'">
              {{ itemProgress(item, progressById, tasks).label }}
            </BaseBadge>
            <span v-if="itemProgress(item, progressById, tasks).followsTask" class="minutes-item__hint">from the task</span>
          </div>
        </li>
      </ul>
    </section>

    <section v-if="next" class="minutes-view__section">
      <component :is="headingTag" class="minutes-view__heading">Next meeting</component>
      <p class="minutes-view__text">{{ next }}</p>
    </section>
  </div>
</template>

<style scoped>
.minutes-view {
  display: grid;
  gap: var(--space-3);
  min-width: 0;
}

.minutes-view__info {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 220px), 1fr));
  gap: var(--space-2) var(--space-4);
  margin: 0;
  padding: var(--space-3);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.minutes-view__info dt {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
}

.minutes-view__info dd {
  display: flex;
  flex-wrap: wrap;
  gap: 4px var(--space-2);
  margin: 2px 0 0;
}

.minutes-view__heading {
  margin-bottom: var(--space-1);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.02em;
  text-transform: uppercase;
}

.minutes-view__text {
  overflow-wrap: anywhere;
  white-space: pre-line;
}

.minutes-view__decision-link {
  margin-left: var(--space-1);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  white-space: nowrap;
}

.minutes-view__muted {
  color: var(--color-text-muted);
}

.minutes-view__agenda,
.minutes-view__list {
  display: grid;
  gap: var(--space-1);
  margin: 0;
  padding-left: var(--space-5, 20px);
}

.minutes-view__person {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.minutes-view__items {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.minutes-item {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.minutes-item__main {
  display: grid;
  flex: 1 1 260px;
  gap: 2px;
  min-width: 0;
}

.minutes-item__title {
  font-weight: var(--weight-medium);
  overflow-wrap: anywhere;
}

.minutes-item__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
}

.minutes-item__status {
  display: grid;
  justify-items: end;
  gap: 2px;
}

.minutes-item__select {
  min-height: 32px;
  padding: 4px 8px;
  font-size: var(--text-sm);
}

.minutes-item__hint {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}
</style>
