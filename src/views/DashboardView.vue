<script setup>
/*
 * Dashboard for the selected project.
 * Data flow: workspace store (selected project) -> dashboardService (REST API)
 * -> pure metric functions -> presentational panels. Changes anyone makes in
 * the project arrive live and refresh it in the background.
 *
 * What comes first depends on who you are in the project (utils/dashboardFocus.js):
 * admins and leads see project performance and team workload, developers their work,
 * QA the testing queue, UI/UX their design work in review, viewers a read-only overview.
 * Everyone gets the blocker radar: the project's work that has stopped moving.
 */
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import ReadOnlyNotice from '@/components/base/ReadOnlyNotice.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import ActivityFeed from '@/components/dashboard/ActivityFeed.vue'
import BlockerRadarPanel from '@/components/dashboard/BlockerRadarPanel.vue'
import MyTasksPanel from '@/components/dashboard/MyTasksPanel.vue'
import RecentTasksPanel from '@/components/dashboard/RecentTasksPanel.vue'
import SprintPanel from '@/components/dashboard/SprintPanel.vue'
import StatCard from '@/components/dashboard/StatCard.vue'
import TeamWorkloadPanel from '@/components/dashboard/TeamWorkloadPanel.vue'
import TodayMeetingsPanel from '@/components/dashboard/TodayMeetingsPanel.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { PERMISSIONS, getProjectRoleMeta, getRoleMeta } from '@/constants/roles.js'
import { fetchBlockerSignals, fetchProjectDashboard } from '@/services/dashboardService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { DASHBOARD_FOCUS, dashboardFocus, showsTeamWorkload } from '@/utils/dashboardFocus.js'
import {
  computeQaSummary,
  computeSprintProgress,
  computeTaskSummary,
  selectMyInReview,
  selectQaQueue,
} from '@/utils/dashboardMetrics.js'
import { findBlockers } from '@/utils/blockers.js'
import { formatLongDate } from '@/utils/dates.js'
import { projectRoleOf } from '@/utils/permissions.js'

const workspace = useWorkspaceStore()
const auth = useAuthStore()

// The QA summary only for those who can see the QA Center in the project (once permissions loaded).
const { data, status, error, reload, refresh, refreshSoon } = useAsyncData(
  () =>
    workspace.currentProjectId && workspace.status === 'ready'
      ? `${workspace.currentProjectId}|${auth.canIn(workspace.currentProjectId, 'qa.view') ? 'qa' : ''}`
      : null,
  (source) => {
    const [projectId, qa] = source.split('|')
    return fetchProjectDashboard(projectId, { qa: qa === 'qa' })
  },
)

// The blocker radar's releases, deployments and Git links, only for those who can see Releases. Loaded on
// their own: if they fail, the radar uses the tasks alone and the rest of the dashboard is unaffected.
const seesReleases = computed(() => auth.canIn(workspace.currentProjectId, 'releases.view'))
const signals = useAsyncData(
  () => (workspace.currentProjectId && workspace.status === 'ready' && seesReleases.value ? workspace.currentProjectId : null),
  (projectId) => fetchBlockerSignals(projectId),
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
// What changes the radar's release data (task changes come with the dashboard's own tasks).
const SIGNAL_EVENTS = new Set(['release.saved', 'deployment.created', 'git.linked'])

useLiveEvents((event) => {
  if (event.type === 'resync') {
    refresh()
    signals.refresh()
  } else if (event.type === 'user.saved') refreshSoon() // a member's name, title or picture
  else if (event.projectId !== workspace.currentProjectId) return
  else if (DASHBOARD_EVENTS.has(event.type)) refreshSoon()
  else if (SIGNAL_EVENTS.has(event.type)) signals.refreshSoon()
})

// A workspace with no project (a new one, or someone not in any yet): nothing to load, so the panels
// would otherwise stay on their placeholders ('idle').
const hasNoProjects = computed(() => workspace.status === 'ready' && workspace.projects.length === 0)

// 'idle' means the workspace (and so the project id) is still loading.
const isLoading = computed(() => status.value === 'idle' || status.value === 'loading')

const tasks = computed(() => data.value?.tasks ?? [])
const activity = computed(() => data.value?.activity ?? [])
const usersById = computed(() =>
  Object.fromEntries((data.value?.members ?? []).map((user) => [user.id, user])),
)

const userId = computed(() => workspace.currentUser?.id ?? null)
const projectRole = computed(() => projectRoleOf(workspace.currentProject, userId.value))
const focus = computed(() => dashboardFocus(workspace.currentUser?.role, projectRole.value))
const members = computed(() => (data.value?.members ?? []).filter((user) => !user.removed))

const taskSummary = computed(() => computeTaskSummary(tasks.value, userId.value))
const qaSummary = computed(() => computeQaSummary(data.value?.qaSummary))
const sprintProgress = computed(() => computeSprintProgress(data.value?.sprint, tasks.value))
const qaQueue = computed(() => selectQaQueue(tasks.value))
const myInReview = computed(() => selectMyInReview(tasks.value, userId.value))
// Waits for the release data only while it is still coming the first time; after that (or without it,
// or when it failed) the radar works from what it has.
const signalsLoading = computed(() => signals.status.value === 'loading' && !signals.data.value)
const signalsFailed = computed(() => seesReleases.value && signals.status.value === 'error')
const blockers = computed(() => {
  if (!data.value) return []
  const extra = seesReleases.value && signals.data.value ? signals.data.value : {}
  return findBlockers({
    tasks: tasks.value,
    gitLinks: extra.gitLinks ?? [],
    deployments: extra.deployments ?? [],
    releases: extra.releases ?? [],
  })
})

/** "Frontend Developer in Customer Portal", or the workspace role for admins, managers and viewers. */
const roleLabel = computed(() => {
  const inProject = getProjectRoleMeta(projectRole.value)?.label
  const role = workspace.currentUser?.role
  if (role === 'member' || (inProject && role !== 'viewer')) return inProject ?? null
  return role ? getRoleMeta(role).label : null
})

// ---------- Summary cards (four per focus) ----------

const plural = (count, one, many) => `${count} ${count === 1 ? one : many}`

const CARDS = {
  assigned: (s) => ({
    id: 'assigned',
    label: 'Assigned to me',
    icon: 'user',
    tone: 'blue',
    value: s.assignedCount,
    meta: s.assignedOverdueCount
      ? `${s.assignedOverdueCount} overdue · ${s.assignedDueThisWeekCount} due this week`
      : `${s.assignedDueThisWeekCount} due this week`,
    metaTone: s.assignedOverdueCount ? 'danger' : 'neutral',
  }),
  inProgress: (s) => ({
    id: 'in-progress',
    label: 'In progress',
    icon: 'activity',
    tone: 'violet',
    value: s.inProgressCount,
    meta: `${s.inReviewCount} more in code review`,
    metaTone: 'neutral',
  }),
  bugs: (s) => ({
    id: 'bugs',
    label: 'Open bugs',
    icon: 'bug',
    tone: 'red',
    value: s.openBugCount,
    meta: s.urgentBugCount ? `${s.urgentBugCount} high or critical` : 'None high or critical',
    metaTone: s.urgentBugCount ? 'danger' : 'success',
  }),
  awaitingQa: (s, qa) => ({
    id: 'awaiting-qa',
    label: 'Awaiting QA',
    icon: 'qa',
    tone: 'teal',
    value: s.awaitingQaCount,
    meta: qa === HIDDEN ? 'Tasks waiting for QA'
      : qa?.passRate != null ? `Last run: ${qa.passRate}% passed · ${qa.failed} failed` : 'No test runs yet',
    metaTone: qa !== HIDDEN && qa?.failed ? 'warning' : 'neutral',
  }),
  openWork: (s) => ({
    id: 'open-work',
    label: 'Open work',
    icon: 'check-square',
    tone: 'blue',
    value: s.openCount,
    meta: s.overdueCount ? `${s.overdueCount} overdue` : 'Nothing overdue',
    metaTone: s.overdueCount ? 'danger' : 'success',
  }),
  unassigned: (s) => ({
    id: 'unassigned',
    label: 'Without an assignee',
    icon: 'user',
    tone: 'violet',
    value: s.unassignedCount,
    meta: s.unassignedCount ? 'Open work nobody has yet' : 'Everything has an owner',
    metaTone: s.unassignedCount ? 'warning' : 'success',
  }),
  myProgress: (s) => ({
    id: 'my-progress',
    label: 'My work in progress',
    icon: 'activity',
    tone: 'violet',
    value: s.myInProgressCount,
    meta: `${s.myInReviewCount} in code review · ${s.myInQaCount} in QA`,
    metaTone: 'neutral',
  }),
  myBugs: (s) => ({
    id: 'my-bugs',
    label: 'Bugs assigned to me',
    icon: 'bug',
    tone: 'red',
    value: s.myOpenBugCount,
    meta: `${plural(s.openBugCount, 'open bug', 'open bugs')} in the project`,
    metaTone: 'neutral',
  }),
  testingQueue: (s) => ({
    id: 'testing-queue',
    label: 'Testing queue',
    icon: 'qa',
    tone: 'teal',
    value: s.awaitingQaCount,
    meta: s.bugsToVerifyCount ? `${plural(s.bugsToVerifyCount, 'bug fix', 'bug fixes')} to verify` : 'No bug fixes to verify',
    metaTone: s.bugsToVerifyCount ? 'warning' : 'success',
  }),
  lastRun: (s, qa) => ({
    id: 'last-run',
    label: 'Last test run',
    icon: 'activity',
    tone: 'violet',
    value: qa?.passRate != null ? `${qa.passRate}%` : '—',
    meta: qa ? `${qa.failed} failed · ${qa.blocked} blocked · ${qa.notRun} not run` : 'No test runs yet',
    metaTone: qa?.failed ? 'warning' : 'neutral',
  }),
  inReview: (s) => ({
    id: 'my-review',
    label: 'In review',
    icon: 'activity',
    tone: 'violet',
    value: s.myInReviewCount,
    meta: `${s.myInProgressCount} more in progress`,
    metaTone: 'neutral',
  }),
  myDone: (s) => ({
    id: 'my-done',
    label: 'Done',
    icon: 'check-square',
    tone: 'teal',
    value: s.myDoneCount,
    meta: 'Assigned to you and finished',
    metaTone: 'success',
  }),
}

/** Passed as the QA summary when the QA Center isn't yours here. */
const HIDDEN = Symbol('hidden')

const CARDS_BY_FOCUS = {
  [DASHBOARD_FOCUS.ADMIN]: ['openWork', 'unassigned', 'bugs', 'awaitingQa'],
  [DASHBOARD_FOCUS.LEAD]: ['openWork', 'unassigned', 'bugs', 'awaitingQa'],
  [DASHBOARD_FOCUS.DEVELOPER]: ['assigned', 'myProgress', 'myBugs', 'awaitingQa'],
  [DASHBOARD_FOCUS.QA]: ['testingQueue', 'assigned', 'bugs', 'lastRun'],
  [DASHBOARD_FOCUS.DESIGN]: ['assigned', 'inReview', 'myDone', 'awaitingQa'],
  [DASHBOARD_FOCUS.VIEWER]: ['openWork', 'inProgress', 'bugs', 'awaitingQa'],
}

// Cards of modules the role permissions don't give you in this project are left out.
const seesQa = computed(() => auth.canIn(workspace.currentProjectId, 'qa.view'))
const seesBugs = computed(() => auth.canIn(workspace.currentProjectId, 'bugs.view'))
const MODULE_CARDS = { lastRun: 'qa', bugs: 'bugs', myBugs: 'bugs' }
const statCards = computed(() =>
  CARDS_BY_FOCUS[focus.value]
    .filter((name) => (MODULE_CARDS[name] === 'qa' ? seesQa.value : MODULE_CARDS[name] === 'bugs' ? seesBugs.value : true))
    .map((name) => CARDS[name](taskSummary.value, seesQa.value ? qaSummary.value : HIDDEN)),
)

// ---------- Workspace overview (admins) ----------

const workspaceOverview = computed(() => {
  const people = workspace.people
  return [
    { label: 'Projects', value: workspace.projects.length },
    { label: 'Active accounts', value: people.filter((user) => user.active).length },
    { label: 'Deactivated', value: people.filter((user) => !user.active).length },
  ]
})
const canManageUsers = computed(() => auth.can(PERMISSIONS.VIEW_USERS))
// "No projects yet": only those who may create one are told to, and only those who may open
// Projects get the link (others would land on "no access").
const canCreateProjects = computed(() => auth.can(PERMISSIONS.CREATE_PROJECTS))
const canOpenProjects = computed(() => auth.canOpenModule('projects'))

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
          <template v-if="roleLabel">
            <span class="dashboard__role">{{ roleLabel }}</span>
          </template>
        </span>
      </template>
    </PageHeader>

    <section
      v-if="focus === DASHBOARD_FOCUS.ADMIN"
      class="workspace-overview"
      aria-label="Workspace overview"
    >
      <dl class="workspace-overview__stats">
        <div v-for="item in workspaceOverview" :key="item.label" class="workspace-overview__stat">
          <dt>{{ item.label }}</dt>
          <dd>{{ item.value }}</dd>
        </div>
      </dl>
      <RouterLink v-if="canManageUsers" :to="{ name: 'team' }" class="btn btn--secondary btn--sm">
        <AppIcon name="shield" :size="16" />
        Team &amp; roles
      </RouterLink>
    </section>

    <ReadOnlyNotice v-if="focus === DASHBOARD_FOCUS.VIEWER" :message="auth.whyReadOnly()" class="dashboard__notice" />

    <StateMessage
      v-if="status === 'error'"
      variant="error"
      title="We couldn't load the dashboard"
      :description="error?.message"
      retryable
      class="dashboard__error"
      @retry="reload"
    />

    <StateMessage
      v-else-if="hasNoProjects"
      icon="folder"
      title="No projects yet"
      :description="canCreateProjects
        ? 'The dashboard shows a project’s work. Create the first project to get started.'
        : 'The dashboard shows a project’s work. A manager or admin can add you to a project.'"
      class="dashboard__error"
    >
      <RouterLink v-if="canOpenProjects" :to="{ name: 'projects' }" class="btn btn--secondary btn--sm">Go to Projects</RouterLink>
    </StateMessage>

    <template v-else>
      <section class="stat-grid" aria-label="Project summary">
        <StatCard v-for="card in statCards" :key="card.id" v-bind="card" :loading="isLoading" />
      </section>

      <div class="dashboard__columns">
        <div class="dashboard__main">
          <TeamWorkloadPanel
            v-if="showsTeamWorkload(focus)"
            :tasks="tasks"
            :members="members"
            :project-key="workspace.currentProject?.key"
            :loading="isLoading"
          />
          <RecentTasksPanel
            v-if="focus === DASHBOARD_FOCUS.QA"
            :items="qaQueue"
            :limit="8"
            :users-by-id="usersById"
            :project-key="workspace.currentProject?.key"
            :loading="isLoading"
            title="Testing queue"
            subtitle="In QA: bug fixes to verify first, then by priority"
            empty-title="Nothing waiting for QA"
            empty-description="Tasks and bug fixes sent to QA show up here."
          />
          <MyTasksPanel
            v-if="focus !== DASHBOARD_FOCUS.VIEWER && !showsTeamWorkload(focus)"
            :tasks="tasks"
            :user-id="userId"
            :project-key="workspace.currentProject?.key"
            :loading="isLoading"
          />
          <RecentTasksPanel
            v-if="focus === DASHBOARD_FOCUS.DESIGN"
            :items="myInReview"
            :users-by-id="usersById"
            :project-key="workspace.currentProject?.key"
            :loading="isLoading"
            title="Your work in review"
            subtitle="Design and UI work waiting for review"
            empty-title="Nothing of yours in review"
            empty-description="When you move your work to In review, it shows up here."
          />
          <RecentTasksPanel
            v-if="focus !== DASHBOARD_FOCUS.QA && focus !== DASHBOARD_FOCUS.DESIGN"
            :tasks="tasks"
            :users-by-id="usersById"
            :project-key="workspace.currentProject?.key"
            :loading="isLoading"
          />
        </div>
        <div class="dashboard__aside">
          <TodayMeetingsPanel />
          <BlockerRadarPanel
            :items="blockers"
            :project-key="workspace.currentProject?.key"
            :show-delivery-link="seesReleases"
            :loading="isLoading || signalsLoading"
            :tasks-only="signalsFailed"
            @retry="signals.reload()"
          />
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

.dashboard__role {
  display: inline-block;
  margin-left: var(--space-1);
  padding: 0 var(--space-2);
  border-radius: var(--radius-full, 999px);
  background: var(--color-bg-subtle);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
}

.dashboard__notice {
  margin-bottom: var(--space-4);
}

/* ---------- Workspace overview (admins) ---------- */
.workspace-overview {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3) var(--space-6);
  margin-bottom: var(--space-4);
  padding: var(--space-3) var(--space-5);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

.workspace-overview__stats {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-6);
  margin: 0;
}

.workspace-overview__stat {
  display: flex;
  align-items: baseline;
  gap: var(--space-2);
}

.workspace-overview__stat dt {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.workspace-overview__stat dd {
  margin: 0;
  color: var(--color-text);
  font-weight: var(--weight-semibold);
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
