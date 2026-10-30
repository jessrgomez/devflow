<script setup>
/*
 * Every task assigned to the signed-in user, across projects: /my-tasks
 * Same board, filters and task details as a project board.
 */
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import KanbanBoard from '@/components/tasks/KanbanBoard.vue'
import TaskDetailsDrawer from '@/components/tasks/TaskDetailsDrawer.vue'
import TaskFilters from '@/components/tasks/TaskFilters.vue'
import TaskFormDialog from '@/components/tasks/TaskFormDialog.vue'
import { useTaskBoardActions } from '@/composables/useTaskBoardActions.js'
import { useTaskFilters } from '@/composables/useTaskFilters.js'
import { useTaskList } from '@/composables/useTaskList.js'
import { fetchAssignedTasks } from '@/services/taskService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { filterTasks } from '@/utils/taskFilters.js'

const workspace = useWorkspaceStore()
const auth = useAuthStore()
const currentUserId = computed(() => workspace.currentUser?.id ?? null)

const board = useTaskList(
  () => currentUserId.value,
  (userId) => fetchAssignedTasks(userId),
  { belongs: (task) => task.assigneeId === currentUserId.value },
)

const actions = useTaskBoardActions(board, {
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
const workableProjects = computed(() => workspace.projects.filter((project) => auth.canWorkIn(project)))
// Bugs move through the bug workflow (Issues & Bugs), so they can't be dragged to another column.
const canMoveTask = (task) => task.type !== 'bug' && auth.canWorkIn(workspace.projectsById[task.projectId])
const openTaskReadOnlyReason = computed(() =>
  !openTaskProject.value || auth.canWorkIn(openTaskProject.value) ? '' : auth.whyReadOnly(),
)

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

    <StateMessage
      v-if="board.status.value === 'error'"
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
        v-if="!isLoading && board.tasks.value.length === 0"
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
.my-tasks-page__state {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}
</style>
