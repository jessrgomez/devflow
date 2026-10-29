<script setup>
/*
 * Dashboard for the selected project.
 * Data flow: workspace store (selected project) -> dashboardService (REST API)
 * -> pure metric functions -> presentational panels. Changes anyone makes in
 * the project arrive live and refresh it in the background.
 */
import { computed } from 'vue'
import PageHeader from '@/components/base/PageHeader.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import ActivityFeed from '@/components/dashboard/ActivityFeed.vue'
import MyTasksPanel from '@/components/dashboard/MyTasksPanel.vue'
import RecentTasksPanel from '@/components/dashboard/RecentTasksPanel.vue'
import SprintPanel from '@/components/dashboard/SprintPanel.vue'
import StatCard from '@/components/dashboard/StatCard.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { fetchProjectDashboard } from '@/services/dashboardService.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import {
  computeQaSummary,
  computeSprintProgress,
  computeTaskSummary,
} from '@/utils/dashboardMetrics.js'
import { formatLongDate } from '@/utils/dates.js'

const workspace = useWorkspaceStore()

const { data, status, error, reload, refresh, refreshSoon } = useAsyncData(
  () => workspace.currentProjectId,
  (projectId) => fetchProjectDashboard(projectId),
)

// Everything that changes the stats, sprint, QA summary, activity feed or member list.
const DASHBOARD_EVENTS = new Set([
  'task.saved',
  'testCase.saved',
  'testResult.saved',
  'message.created',
  'channel.created',
  'project.saved',
])

useLiveEvents((event) => {
  if (event.type === 'resync') refresh()
  else if (event.type === 'user.saved') refreshSoon() // a member's name, title or picture
  else if (DASHBOARD_EVENTS.has(event.type) && event.projectId === workspace.currentProjectId) refreshSoon()
})

// 'idle' means the workspace (and so the project id) is still loading.
const isLoading = computed(() => status.value === 'idle' || status.value === 'loading')

const tasks = computed(() => data.value?.tasks ?? [])
const activity = computed(() => data.value?.activity ?? [])
const usersById = computed(() =>
  Object.fromEntries((data.value?.members ?? []).map((user) => [user.id, user])),
)

const taskSummary = computed(() => computeTaskSummary(tasks.value, workspace.currentUser?.id))
const qaSummary = computed(() => computeQaSummary(data.value?.qaSummary))
const sprintProgress = computed(() => computeSprintProgress(data.value?.sprint, tasks.value))

const statCards = computed(() => {
  const summary = taskSummary.value
  const qa = qaSummary.value

  return [
    {
      id: 'assigned',
      label: 'Assigned to me',
      icon: 'user',
      tone: 'blue',
      value: summary.assignedCount,
      meta: summary.assignedOverdueCount
        ? `${summary.assignedOverdueCount} overdue · ${summary.assignedDueThisWeekCount} due this week`
        : `${summary.assignedDueThisWeekCount} due this week`,
      metaTone: summary.assignedOverdueCount ? 'danger' : 'neutral',
    },
    {
      id: 'in-progress',
      label: 'In progress',
      icon: 'activity',
      tone: 'violet',
      value: summary.inProgressCount,
      meta: `${summary.inReviewCount} more in code review`,
      metaTone: 'neutral',
    },
    {
      id: 'bugs',
      label: 'Open bugs',
      icon: 'bug',
      tone: 'red',
      value: summary.openBugCount,
      meta: summary.urgentBugCount
        ? `${summary.urgentBugCount} high or critical`
        : 'None high or critical',
      metaTone: summary.urgentBugCount ? 'danger' : 'success',
    },
    {
      id: 'awaiting-qa',
      label: 'Awaiting QA',
      icon: 'qa',
      tone: 'teal',
      value: summary.awaitingQaCount,
      meta:
        qa?.passRate != null
          ? `Last run: ${qa.passRate}% passed · ${qa.failed} failed`
          : 'No test runs yet',
      metaTone: qa?.failed ? 'warning' : 'neutral',
    },
  ]
})

const firstName = computed(() => workspace.currentUser?.name.split(' ')[0] ?? '')

const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 12) return 'Good morning'
  if (hour < 18) return 'Good afternoon'
  return 'Good evening'
})

const todayLabel = formatLongDate()
</script>

<template>
  <div class="dashboard">
    <PageHeader>
      <template #eyebrow>{{ todayLabel }}</template>
      <template #title>
        {{ greeting }}<template v-if="firstName">, {{ firstName }}</template>
      </template>
      <template #subtitle>
        <span v-if="workspace.currentProject">
          Here's what's happening in <strong>{{ workspace.currentProject.name }}</strong>.
        </span>
      </template>
    </PageHeader>

    <StateMessage
      v-if="status === 'error'"
      variant="error"
      title="We couldn't load the dashboard"
      :description="error?.message"
      retryable
      class="dashboard__error"
      @retry="reload"
    />

    <template v-else>
      <section class="stat-grid" aria-label="Project summary">
        <StatCard v-for="card in statCards" :key="card.id" v-bind="card" :loading="isLoading" />
      </section>

      <div class="dashboard__columns">
        <div class="dashboard__main">
          <MyTasksPanel
            :tasks="tasks"
            :user-id="workspace.currentUser?.id"
            :project-key="workspace.currentProject?.key"
            :loading="isLoading"
          />
          <RecentTasksPanel
            :tasks="tasks"
            :users-by-id="usersById"
            :project-key="workspace.currentProject?.key"
            :loading="isLoading"
          />
        </div>
        <div class="dashboard__aside">
          <SprintPanel :sprint="sprintProgress" :loading="isLoading" />
          <ActivityFeed :items="activity" :users-by-id="usersById" :loading="isLoading" />
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
/* Layout responds to the content width (the sidebar takes space on tablet/desktop). */
.dashboard {
  container-type: inline-size;
}

.dashboard__error {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

/* ---------- Summary cards ---------- */
.stat-grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: var(--space-4);
  margin-bottom: var(--space-6);
}

/* ---------- Two-column content ---------- */
.dashboard__columns {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: var(--space-6);
}

.dashboard__main,
.dashboard__aside {
  display: grid;
  align-content: start;
  gap: var(--space-6);
  min-width: 0;
}

@container (min-width: 320px) {
  .stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: var(--space-3);
  }
}

@container (min-width: 600px) {
  .stat-grid {
    gap: var(--space-4);
  }
}

@container (min-width: 900px) {
  .stat-grid {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}

/* ~1280px laptop screens and wider get the side column (even with a visible scrollbar). */
@container (min-width: 920px) {
  .dashboard__columns {
    grid-template-columns: minmax(0, 1.75fr) minmax(320px, 1fr);
  }
}
</style>
