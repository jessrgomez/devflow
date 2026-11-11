<script setup>
/*
 * One page of bugs. Each row opens the bug's page. A row is a card on narrow
 * screens and a table-like line on wide ones (container queries: the page's
 * width, not the window's). In the Android app, a bug reported offline shows
 * "Draft" (it has no key yet), and one with unsent changes "Pending sync".
 */
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import TaskPriority from '@/components/tasks/TaskPriority.vue'
import { getBugStatusMeta, getSeverityMeta } from '@/constants/bugMeta.js'
import { formatRelativeTime } from '@/utils/dates.js'

defineProps({
  bugs: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  projectsById: { type: Object, default: () => ({}) },
  /** Shows each bug's project (the all-projects view). */
  showProject: { type: Boolean, default: false },
  loading: { type: Boolean, default: false },
})
</script>

<template>
  <div class="bug-list" :aria-busy="loading">
    <div class="bug-list__head" aria-hidden="true">
      <span>Bug</span>
      <span>Status</span>
      <span>Severity</span>
      <span>Priority</span>
      <span>Assignee</span>
      <span>Updated</span>
    </div>

    <ul v-if="loading" role="list" class="bug-list__rows" aria-label="Loading bugs">
      <li v-for="n in 5" :key="n" class="bug-row bug-row--skeleton">
        <span class="skeleton" style="width: 70%; height: 16px" />
        <span class="skeleton" style="width: 90px; height: 20px" />
      </li>
    </ul>

    <ul v-else role="list" class="bug-list__rows">
      <li v-for="bug in bugs" :key="bug.id" class="bug-row">
        <div class="bug-row__main">
          <span class="bug-row__meta">
            <span class="task-key">{{ bug.localDraft ? 'Draft' : bug.key }}</span>
            <BaseBadge
              v-if="bug.pendingSync"
              tone="amber"
              icon="clock"
              title="Changes to this bug haven’t been sent to the server yet."
            >
              Pending sync
            </BaseBadge>
            <span v-if="showProject && projectsById[bug.projectId]" class="bug-row__project">
              {{ projectsById[bug.projectId].name }}
            </span>
          </span>
          <RouterLink
            :to="{ name: 'bug', params: { bugKey: bug.key } }"
            class="bug-row__title task-link"
            :data-bug-key="bug.key"
          >
            {{ bug.title }}
          </RouterLink>
        </div>
        <span class="bug-row__cell">
          <span class="bug-row__label">Status</span>
          <BaseBadge :tone="getBugStatusMeta(bug.status).tone" dot>{{ getBugStatusMeta(bug.status).label }}</BaseBadge>
        </span>
        <span class="bug-row__cell">
          <span class="bug-row__label">Severity</span>
          <BaseBadge :tone="getSeverityMeta(bug.severity).tone">{{ getSeverityMeta(bug.severity).label }}</BaseBadge>
        </span>
        <span class="bug-row__cell">
          <span class="bug-row__label">Priority</span>
          <TaskPriority :priority="bug.priority" />
        </span>
        <span class="bug-row__cell bug-row__assignee">
          <span class="bug-row__label">Assignee</span>
          <BaseAvatar :user="usersById[bug.assigneeId] ?? null" :size="22" decorative />
          <span class="bug-row__name">{{ usersById[bug.assigneeId]?.name ?? 'Unassigned' }}</span>
        </span>
        <span class="bug-row__cell bug-row__updated">
          <span class="bug-row__label">Updated</span>
          <time :datetime="bug.updatedAt">{{ formatRelativeTime(bug.updatedAt) }}</time>
        </span>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.bug-list__head {
  display: none;
}

.bug-list__rows {
  display: grid;
}

.bug-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-2) var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--color-border);
}

.bug-row:last-child {
  border-bottom: none;
}

.bug-row--skeleton {
  grid-template-columns: 1fr auto;
  align-items: center;
}

.bug-row__main {
  display: grid;
  grid-column: 1 / -1;
  gap: 2px;
  min-width: 0;
}

.bug-row__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.bug-row__project {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.bug-row__title {
  font-weight: var(--weight-semibold);
  overflow-wrap: anywhere;
}

.bug-row__cell {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
  font-size: var(--text-sm);
}

.bug-row__label {
  width: 100%;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.bug-row__assignee {
  flex-wrap: nowrap;
}

.bug-row__assignee .bug-row__label {
  display: none;
}

.bug-row__name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.bug-row__updated {
  color: var(--color-text-muted);
}

.bug-row__updated .bug-row__label {
  display: none;
}

/* Wide: one line per bug, under a header row. */
@container (min-width: 820px) {
  .bug-list__head,
  .bug-row {
    grid-template-columns: minmax(0, 3fr) 130px 100px 100px minmax(0, 1.3fr) 110px;
    align-items: center;
  }

  .bug-list__head {
    display: grid;
    gap: var(--space-3);
    padding: var(--space-2) var(--space-4);
    border-bottom: 1px solid var(--color-border);
    color: var(--color-text-muted);
    font-size: var(--text-xs);
    font-weight: var(--weight-semibold);
    text-transform: uppercase;
    letter-spacing: 0.04em;
  }

  .bug-row__main {
    grid-column: auto;
  }

  .bug-row__label {
    display: none;
  }

  .bug-row--skeleton {
    grid-template-columns: 1fr auto;
  }
}
</style>
