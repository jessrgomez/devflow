<script setup>
/*
 * Every task assigned to the signed-in user, across projects: /my-tasks
 * Same board, filters and task details as a project board.
 *
 * People who assign work in a project (its Project Manager, Team Lead or Tech Lead,
 * managers and admins: tasks.assign) also get /my-tasks?view=team, the open work of
 * each member of those projects.
 *
 * Android app (useLocalTasks): offline, the tasks as last kept on the phone; new tasks and changes
 * are saved there and marked "Pending sync" (nothing is sent: Step 8). The team view needs the
 * server.
 */
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import TeamWorkloadPanel from '@/components/dashboard/TeamWorkloadPanel.vue'
import KanbanBoard from '@/components/tasks/KanbanBoard.vue'
import TaskDetailsDrawer from '@/components/tasks/TaskDetailsDrawer.vue'
import TaskFilters from '@/components/tasks/TaskFilters.vue'
import TaskFormDialog from '@/components/tasks/TaskFormDialog.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { useLocalTasks } from '@/composables/useLocalTasks.js'
import { useTaskBoardActions } from '@/composables/useTaskBoardActions.js'
import { useTaskFilters } from '@/composables/useTaskFilters.js'
import { useTaskList } from '@/composables/useTaskList.js'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { fetchProjectTasks } from '@/services/taskService.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { formatRelativeTime } from '@/utils/dates.js'
import { filterTasks } from '@/utils/taskFilters.js'

const workspace = useWorkspaceStore()
const perms = usePermissions()
const route = useRoute()
const local = useLocalTasks()
const currentUserId = computed(() => workspace.currentUser?.id ?? null)

// ---------- Team workload (?view=team) ----------

/** The projects where this person assigns work: theirs to keep an eye on (online only). */
const leadProjects = computed(() =>
  local.offline.value
    ? []
    : workspace.projects.filter((project) => perms.canIn(PROJECT_PERMISSIONS.ASSIGN_TASKS, project)),
)
const showingTeam = computed(() => route.query.view === 'team' && leadProjects.value.length > 0)

const team = useAsyncData(
  () => (showingTeam.value ? leadProjects.value.map((project) => project.id).join(',') : null),
  async () => {
    const projects = leadProjects.value
    const taskLists = await Promise.all(projects.map((project) => fetchProjectTasks(project.id)))
    return projects.map((project, index) => ({ project, tasks: taskLists[index] }))
  },
)
const teamLoading = computed(() => team.status.value === 'idle' || team.status.value === 'loading')

useLiveEvents((event) => {
  if (!showingTeam.value) return
  if (event.type === 'resync') team.refresh()
  else if (event.type === 'task.saved' && leadProjects.value.some((project) => project.id === event.projectId)) {
    team.refreshSoon()
  }
})

// Loaded again when the app goes offline or comes back (from the phone, or from the server).
const board = useTaskList(
  () => (currentUserId.value ? `${currentUserId.value}:${local.offline.value ? 'offline' : 'online'}` : null),
  () => local.loadAssigned(currentUserId.value),
  { belongs: (task) => task.assigneeId === currentUserId.value, local },
)

// ---------- Saved on this phone (Android app) ----------
const cachedAtText = computed(() => (local.cachedAt.value ? formatRelativeTime(local.cachedAt.value) : ''))
const pendingText = computed(() => {
  const count = local.pendingCount.value
  return count === 1 ? '1 change' : `${count} changes`
})

const actions = useTaskBoardActions(board, {
  moveDenial: (task, status) => perms.moveDenial(task, status),
  removedMessage: (task) => {
    const assignee = workspace.usersById[task.assigneeId]
    return assignee
      ? `${task.key} is assigned to ${assignee.name} now, so it's no longer in My Tasks.`
      : `${task.key} is unassigned now, so it's no longer in My Tasks.`
  },
})

const { filters, activeFilterCount, setFilter, clearFilters } = useTaskFilters([
  'q',
  'project',
  'priority',
  'type',
])

const isLoading = computed(
  () =>
    workspace.status === 'idle' ||
    workspace.status === 'loading' ||
    board.status.value === 'idle' ||
    board.status.value === 'loading',
)
const visibleTasks = computed(() => filterTasks(board.tasks.value, filters.value))
const openTasks = computed(() => board.tasks.value.filter((task) => task.status !== 'done'))
const openTaskProjectCount = computed(() => new Set(openTasks.value.map((task) => task.projectId)).size)
const summaryText = computed(() => {
  const taskCount = openTasks.value.length
  const projectCount = openTaskProjectCount.value
  if (taskCount === 0) return 'You have no open tasks right now.'
  const tasks = `${taskCount} open ${taskCount === 1 ? 'task' : 'tasks'}`
  const projects = `${projectCount} ${projectCount === 1 ? 'project' : 'projects'}`
  return `${tasks} assigned to you in ${projects}.`
})

const projectOptions = computed(() =>
  workspace.projects.map((project) => ({ value: project.id, label: project.name })),
)
const openTaskProject = computed(() =>
  actions.openTask.value ? workspace.projectsById[actions.openTask.value.projectId] : null,
)
// What may be changed depends on each task's project (the API enforces the same rules).
const workableProjects = computed(() =>
  workspace.projects.filter((project) => perms.canIn(PROJECT_PERMISSIONS.CREATE_TASKS, project)),
)
// Bugs move through the bug workflow (Issues & Bugs), so they can't be dragged to another column.
const canMoveTask = (task) =>
  task.type !== 'bug' &&
  !local.editDenial(task) &&
  perms.canIn(PROJECT_PERMISSIONS.UPDATE_TASKS, workspace.projectsById[task.projectId])
const openTaskReadOnlyReason = computed(() => {
  if (!openTaskProject.value) return ''
  const localDenial = local.editDenial(actions.openTask.value)
  if (localDenial) return localDenial
  const isBug = actions.openTask.value?.type === 'bug'
  return perms.whyNot(
    isBug ? PROJECT_PERMISSIONS.UPDATE_BUGS : PROJECT_PERMISSIONS.UPDATE_TASKS,
    undefined,
    openTaskProject.value,
  )
})

// New tasks default to the project in the filter, else the project selected in the top bar.
const defaultProjectId = computed(() => {
  const preferred = filters.value.project || workspace.currentProjectId
  return workableProjects.value.some((project) => project.id === preferred)
    ? preferred
    : (workableProjects.value[0]?.id ?? null)
})
</script>

<template>
  <div class="my-tasks-page">
    <PageHeader title="My Tasks">
      <template #subtitle>
        <template v-if="!isLoading && board.status.value === 'success'">{{ summaryText }}</template>
        <template v-else>Tasks assigned to you across all projects.</template>
      </template>
      <template #actions>
        <button
          v-if="workableProjects.length"
          type="button"
          class="btn btn--primary"
          :disabled="isLoading"
          @click="actions.openCreateTask"
        >
          <AppIcon name="plus" :size="16" />
          New task
        </button>
      </template>
    </PageHeader>

    <p v-if="local.offline.value" class="local-note" role="status">
      <AppIcon name="wifi-off" :size="14" />
      <span>
        Showing the tasks saved on this phone<template v-if="cachedAtText">, last updated {{ cachedAtText }}</template>.
        They may be out of date.
        <template v-if="local.pendingCount.value">
          {{ pendingText }} saved here {{ local.pendingCount.value === 1 ? 'hasn’t' : 'haven’t' }} been sent to the server yet.
        </template>
      </span>
    </p>
    <p v-else-if="local.pendingCount.value" class="local-note" role="status">
      <AppIcon name="clock" :size="14" />
      <span>
        {{ pendingText }} made offline {{ local.pendingCount.value === 1 ? 'hasn’t' : 'haven’t' }} been sent to the
        server yet. Tasks marked “Pending sync” can’t be changed online until then.
      </span>
    </p>

    <nav v-if="leadProjects.length" class="view-tabs" aria-label="My Tasks views">
      <RouterLink
        :to="{ query: { ...route.query, view: undefined } }"
        class="view-tabs__tab"
        :aria-current="showingTeam ? undefined : 'page'"
      >
        Assigned to me
      </RouterLink>
      <RouterLink
        :to="{ query: { ...route.query, view: 'team', task: undefined } }"
        class="view-tabs__tab"
        :aria-current="showingTeam ? 'page' : undefined"
      >
        Team workload
      </RouterLink>
    </nav>

    <section v-if="showingTeam" aria-label="Team workload">
      <StateMessage
        v-if="team.status.value === 'error'"
        variant="error"
        title="We couldn't load the team's work"
        :description="team.error.value?.message"
        retryable
        class="my-tasks-page__state"
        @retry="team.reload"
      />
      <div v-else class="workload-grid">
        <template v-if="teamLoading">
          <TeamWorkloadPanel v-for="project in leadProjects" :key="project.id" :title="project.name" loading />
        </template>
        <template v-else>
          <TeamWorkloadPanel
            v-for="entry in team.data.value ?? []"
            :key="entry.project.id"
            :tasks="entry.tasks"
            :members="workspace.membersOf(entry.project)"
            :project-key="entry.project.key"
            :title="entry.project.name"
            subtitle="Open work per member. Select someone to see their tasks on the board."
          />
        </template>
      </div>
    </section>

    <StateMessage
      v-else-if="board.status.value === 'error'"
      variant="error"
      title="We couldn't load your tasks"
      :description="board.error.value?.message"
      retryable
      class="my-tasks-page__state"
      @retry="board.reload"
    />

    <template v-else>
      <TaskFilters
        :filters="filters"
        :project-options="projectOptions"
        :active-filter-count="activeFilterCount"
        :result-count="visibleTasks.length"
        :total-count="board.tasks.value.length"
        :disabled="isLoading"
        @change="setFilter"
        @clear="clearFilters"
      />

      <StateMessage
        v-if="!isLoading && board.tasks.value.length === 0 && local.offline.value && !local.cachedAt.value"
        icon="wifi-off"
        title="No tasks saved on this phone yet"
        description="Open My Tasks while you’re online, and your tasks are kept here for offline use."
        class="my-tasks-page__state"
      />

      <StateMessage
        v-else-if="!isLoading && board.tasks.value.length === 0"
        icon="check-circle"
        title="Nothing is assigned to you"
        description="Tasks assigned to you in any project will show up here."
        class="my-tasks-page__state"
      >
        <RouterLink to="/projects" class="btn btn--secondary btn--sm">Browse projects</RouterLink>
      </StateMessage>

      <StateMessage
        v-else-if="!isLoading && visibleTasks.length === 0"
        icon="filter"
        title="No tasks match these filters"
        description="Try a different search or clear the filters."
        class="my-tasks-page__state"
      >
        <button type="button" class="btn btn--secondary btn--sm" @click="clearFilters">Clear filters</button>
      </StateMessage>

      <KanbanBoard
        v-else
        :tasks="visibleTasks"
        :users-by-id="workspace.usersById"
        :projects-by-id="workspace.projectsById"
        :task-link="actions.taskLink"
        :loading="isLoading"
        :can-move="canMoveTask"
        @move-task="actions.changeStatus"
      />
    </template>

    <TaskDetailsDrawer
      :open="Boolean(actions.openTaskKey.value) && !isLoading && board.status.value === 'success'"
      :task="actions.openTask.value"
      :task-key="actions.openTaskKey.value"
      :project="openTaskProject"
      :users-by-id="workspace.usersById"
      show-project-link
      :saving-status="actions.savingStatusTaskId.value === actions.openTask.value?.id"
      :feedback="actions.detailsFeedback.value"
      :read-only-reason="openTaskReadOnlyReason"
      :status-denial="(status) => perms.moveDenial(actions.openTask.value, status)"
      @close="actions.closeTaskDetails"
      @edit="actions.openEditTask"
      @change-status="actions.changeStatus"
    />

    <TaskFormDialog
      :open="actions.taskForm.open"
      :task="actions.taskForm.task"
      :projects="workableProjects"
      :default-project-id="defaultProjectId"
      :default-assignee-id="currentUserId"
      :users-by-id="workspace.usersById"
      :submit="actions.submitTask"
      @close="actions.closeTaskForm"
    />
  </div>
</template>

<style scoped>
.view-tabs {
  display: flex;
  gap: var(--space-1);
  margin-bottom: var(--space-4);
  border-bottom: 1px solid var(--color-border);
}

.view-tabs__tab {
  margin-bottom: -1px;
  padding: var(--space-2) var(--space-3);
  border-bottom: 2px solid transparent;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.view-tabs__tab:hover {
  color: var(--color-text);
}

.view-tabs__tab[aria-current='page'] {
  border-bottom-color: var(--color-primary-600);
  color: var(--color-text);
}

.local-note {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  margin: 0 0 var(--space-4);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.local-note :deep(svg) {
  flex-shrink: 0;
  margin-top: 3px;
}

.workload-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 340px), 1fr));
  align-items: start;
  gap: var(--space-4);
}

.my-tasks-page__state {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}
</style>
