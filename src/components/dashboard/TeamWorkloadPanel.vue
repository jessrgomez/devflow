<script setup>
/*
 * Open work per project member, for leads, managers and admins (dashboard and My Tasks).
 * Each row links to the project board filtered to that person.
 */
import { computed } from 'vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import ProgressBar from '@/components/base/ProgressBar.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { computeTeamWorkload } from '@/utils/dashboardMetrics.js'

const props = defineProps({
  tasks: { type: Array, default: () => [] },
  /** The project's members (users). */
  members: { type: Array, default: () => [] },
  projectKey: { type: String, default: null },
  loading: { type: Boolean, default: false },
  title: { type: String, default: 'Team workload' },
  subtitle: { type: String, default: 'Open work per member of this project' },
  headingLevel: { type: Number, default: 2 },
})

const workload = computed(() => computeTeamWorkload(props.tasks, props.members))

function boardLink(assignee) {
  return { name: 'project-board', params: { projectKey: props.projectKey }, query: { assignee } }
}

function details(row) {
  const parts = []
  if (row.inProgressCount) parts.push(`${row.inProgressCount} in progress`)
  if (row.inQaCount) parts.push(`${row.inQaCount} in QA`)
  if (row.openPoints) parts.push(`${row.openPoints} pts`)
  return parts.join(' · ') || 'Nothing in progress'
}
</script>

<template>
  <BasePanel :title="title" :subtitle="subtitle" :heading-level="headingLevel" flush>
    <ul v-if="loading" class="workload" aria-busy="true">
      <li v-for="n in 4" :key="n" class="workload__row">
        <span class="skeleton" style="width: 28px; height: 28px; border-radius: 50%" />
        <span class="skeleton" style="width: 60%; height: 14px" />
      </li>
    </ul>

    <StateMessage
      v-else-if="workload.rows.length === 0"
      compact
      title="No members yet"
      description="Add people to this project to see their workload."
    />

    <ul v-else class="workload">
      <li v-for="row in workload.rows" :key="row.user.id" class="workload__row">
        <BaseAvatar :user="row.user" :size="28" decorative />
        <div class="workload__main">
          <div class="workload__line">
            <RouterLink v-if="projectKey" :to="boardLink(row.user.id)" class="workload__name">
              {{ row.user.name }}
            </RouterLink>
            <span v-else class="workload__name">{{ row.user.name }}</span>
            <span class="workload__count">
              <strong>{{ row.openCount }}</strong> open
              <span v-if="row.overdueCount" class="workload__overdue">· {{ row.overdueCount }} overdue</span>
            </span>
          </div>
          <ProgressBar :value="row.share" size="sm" :label="`${row.user.name}: ${row.openCount} open tasks`" />
          <span class="workload__details">{{ details(row) }}</span>
        </div>
      </li>
    </ul>

    <template v-if="!loading && workload.unassignedCount" #footer>
      <RouterLink v-if="projectKey" :to="boardLink('unassigned')" class="workload__unassigned">
        {{ workload.unassignedCount }} open {{ workload.unassignedCount === 1 ? 'task has' : 'tasks have' }} no assignee
      </RouterLink>
    </template>
  </BasePanel>
</template>

<style scoped>
.workload {
  margin: 0;
  padding: 0;
  list-style: none;
}

.workload__row {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-5);
  border-bottom: 1px solid var(--color-gray-100);
}

.workload__row:last-child {
  border-bottom: 0;
}

.workload__main {
  display: grid;
  flex: 1;
  gap: var(--space-1);
  min-width: 0;
}

.workload__line {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-3);
}

.workload__name {
  overflow: hidden;
  color: var(--color-text);
  font-weight: var(--weight-medium);
  text-overflow: ellipsis;
  white-space: nowrap;
}

a.workload__name:hover {
  text-decoration: underline;
}

.workload__count {
  flex-shrink: 0;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.workload__count strong {
  color: var(--color-text);
}

.workload__overdue {
  color: var(--tone-red-fg);
}

.workload__details {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.workload__unassigned {
  color: var(--color-primary-600);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}
</style>
