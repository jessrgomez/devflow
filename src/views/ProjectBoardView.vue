<script setup>
/*
 * Kanban board for one project: /projects/:projectKey
 * Filters and the open task live in the URL (?q=&assignee=&priority=&type=&task=).
 */
import { computed, reactive, watch } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import AvatarStack from '@/components/base/AvatarStack.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import CallActions from '@/components/meetings/CallActions.vue'
import ReadOnlyNotice from '@/components/base/ReadOnlyNotice.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import ProjectFormDialog from '@/components/projects/ProjectFormDialog.vue'
import KanbanBoard from '@/components/tasks/KanbanBoard.vue'
import TaskDetailsDrawer from '@/components/tasks/TaskDetailsDrawer.vue'
import TaskFilters from '@/components/tasks/TaskFilters.vue'
import TaskFormDialog from '@/components/tasks/TaskFormDialog.vue'
import { useLocalTasks } from '@/composables/useLocalTasks.js'
import { useTaskBoardActions } from '@/composables/useTaskBoardActions.js'
import { useTaskFilters } from '@/composables/useTaskFilters.js'
import { useTaskList } from '@/composables/useTaskList.js'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { fetchProjectTasks } from '@/services/taskService.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { filterTasks } from '@/utils/taskFilters.js'

const route = useRoute()
const workspace = useWorkspaceStore()
const toast = useToastStore()

const project = computed(() => workspace.findProjectByKey(route.params.projectKey))
const currentUserId = computed(() => workspace.currentUser?.id ?? null)
const isWorkspaceLoading = computed(() => workspace.status === 'idle' || workspace.status === 'loading')
const projectNotFound = computed(() => workspace.status === 'ready' && !project.value)

// Opening a project's board also makes it the selected project in the top bar.
watch(
  project,
  (current) => {
    if (!current) return
    workspace.selectProject(current.id)
    document.title = `${current.name} board · DevFlow`
  },
  { immediate: true },
)

// Android app: tasks with changes saved on the phone and not sent yet show them, and can't change
// here until they're sent (useLocalTasks). A browser loads the board as before.
const local = useLocalTasks()
const board = useTaskList(
  () => project.value?.id,
  async (projectId) => local.withPendingOnline(await fetchProjectTasks(projectId), { projectId }),
  { belongs: (task) => task.projectId === project.value?.id, local },
)

const actions = useTaskBoardActions(board, {
  moveDenial: (task, status) => perms.moveDenial(task, status),
  removedMessage: (task) => `${task.key} was moved out of this project.`,
})

const { filters, activeFilterCount, setFilter, clearFilters } = useTaskFilters([
  'q',
  'assignee',
  'priority',
  'type',
])

const isBoardLoading = computed(
  () => isWorkspaceLoading.value || board.status.value === 'idle' || board.status.value === 'loading',
)
const visibleTasks = computed(() =>
  filterTasks(board.tasks.value, filters.value, { currentUserId: currentUserId.value }),
)

const members = computed(() => workspace.membersOf(project.value))
const assigneeOptions = computed(() => [
  { value: 'me', label: 'Assigned to me' },
  { value: 'unassigned', label: 'Unassigned' },
  ...members.value
    .filter((user) => user.id !== currentUserId.value)
    .map((user) => ({ value: user.id, label: user.name })),
])

// ---------- What this person may change (the API enforces the same rules) ----------
const perms = usePermissions(project)
const canEditProject = computed(
  () => perms.canIn(PROJECT_PERMISSIONS.UPDATE_PROJECT) || perms.canIn(PROJECT_PERMISSIONS.MANAGE_PROJECT_SETTINGS),
)
const canCreateTasks = computed(() => perms.canIn(PROJECT_PERMISSIONS.CREATE_TASKS))
const canUpdateTasks = computed(() => perms.canIn(PROJECT_PERMISSIONS.UPDATE_TASKS))
const readOnlyReason = perms.readOnlyReason
// The task drawer: editing needs tasks.update (restrictions can take it away).
const taskReadOnlyReason = computed(
  () => local.editDenial(actions.openTask.value) || perms.whyNot(PROJECT_PERMISSIONS.UPDATE_TASKS),
)
// Bugs move through the bug workflow (Issues & Bugs), so they can't be dragged to another column.
const canMoveTask = (task) => canUpdateTasks.value && task.type !== 'bug' && !local.editDenial(task)

// ---------- Edit project (name, color, members) ----------
const projectDialog = reactive({ open: false })

async function saveProject(values) {
  const saved = await workspace.updateProject(project.value.id, values)
  toast.success(`Saved changes to ${saved.name}.`)
}
</script>

<template>
  <div class="board-page">
    <div v-if="isWorkspaceLoading" class="board-page__header-skeleton" aria-label="Loading project">
      <span class="skeleton" style="width: 120px; height: 14px" />
      <span class="skeleton" style="width: 260px; height: 30px" />
    </div>

    <StateMessage
      v-else-if="projectNotFound"
      icon="folder"
      title="Project not found"
      :description="`There's no project with the key “${route.params.projectKey}”.`"
      class="board-page__state"
    >
      <RouterLink to="/projects" class="btn btn--secondary btn--sm">See all projects</RouterLink>
    </StateMessage>

    <template v-else-if="project">
      <PageHeader>
        <template #eyebrow>
          <nav aria-label="Breadcrumb" class="breadcrumb">
            <RouterLink to="/projects">Projects</RouterLink>
            <span aria-hidden="true">/</span>
            <span aria-current="page">{{ project.key }}</span>
          </nav>
        </template>
        <template #title>
          <span class="board-page__title">
            <span class="project-mark" :style="{ backgroundColor: project.color }" aria-hidden="true">
              {{ project.key.charAt(0) }}
            </span>
            {{ project.name }}
          </span>
        </template>
        <template #subtitle>{{ project.description || 'No description yet.' }}</template>
        <template #actions>
          <AvatarStack :users="members" :size="30" class="board-page__members" />
          <CallActions :project="project" :with-start="false" />
          <button v-if="canEditProject" type="button" class="btn btn--secondary" @click="projectDialog.open = true">
            <AppIcon name="pencil" :size="14" />
            Edit project
          </button>
          <button
            v-if="canCreateTasks"
            type="button"
            class="btn btn--primary"
            :disabled="isBoardLoading || board.status.value === 'error'"
            @click="actions.openCreateTask"
          >
            <AppIcon name="plus" :size="16" />
            New task
          </button>
        </template>
      </PageHeader>

      <ReadOnlyNotice v-if="readOnlyReason" :message="readOnlyReason" />

      <StateMessage
        v-if="board.status.value === 'error'"
        variant="error"
        title="We couldn't load this board"
        :description="board.error.value?.message"
        retryable
        class="board-page__state"
        @retry="board.reload"
      />

      <template v-else>
        <TaskFilters
          :filters="filters"
          :assignee-options="assigneeOptions"
          :active-filter-count="activeFilterCount"
          :result-count="visibleTasks.length"
          :total-count="board.tasks.value.length"
          :disabled="isBoardLoading"
          @change="setFilter"
          @clear="clearFilters"
        />

        <StateMessage
          v-if="!isBoardLoading && board.tasks.value.length === 0"
          icon="kanban"
          title="No tasks in this project yet"
          :description="canCreateTasks ? 'Create the first task to start the board.' : 'Tasks will show up here once the team adds them.'"
          class="board-page__state"
        >
          <button v-if="canCreateTasks" type="button" class="btn btn--primary btn--sm" @click="actions.openCreateTask">
            <AppIcon name="plus" :size="14" />
            Create a task
          </button>
        </StateMessage>

        <StateMessage
          v-else-if="!isBoardLoading && visibleTasks.length === 0"
          icon="filter"
          title="No tasks match these filters"
          description="Try a different search or clear the filters."
          class="board-page__state"
        >
          <button type="button" class="btn btn--secondary btn--sm" @click="clearFilters">Clear filters</button>
        </StateMessage>

        <KanbanBoard
          v-else
          :tasks="visibleTasks"
          :users-by-id="workspace.usersById"
          :task-link="actions.taskLink"
          :loading="isBoardLoading"
          :can-move="canMoveTask"
          @move-task="actions.changeStatus"
        />
        <p v-if="!isBoardLoading && visibleTasks.length && canUpdateTasks" class="board-page__hint">
          Drag cards between columns, or open a task to change its status.
        </p>
      </template>

      <TaskDetailsDrawer
        :open="Boolean(actions.openTaskKey.value) && !isBoardLoading && board.status.value === 'success'"
        :task="actions.openTask.value"
        :task-key="actions.openTaskKey.value"
        :project="project"
        :users-by-id="workspace.usersById"
        :saving-status="actions.savingStatusTaskId.value === actions.openTask.value?.id"
        :feedback="actions.detailsFeedback.value"
        :read-only-reason="taskReadOnlyReason"
        :status-denial="(status) => perms.moveDenial(actions.openTask.value, status)"
        @close="actions.closeTaskDetails"
        @edit="actions.openEditTask"
        @change-status="actions.changeStatus"
      />

      <TaskFormDialog
        :open="actions.taskForm.open"
        :task="actions.taskForm.task"
        :projects="[project]"
        :locked-project-id="project.id"
        :default-assignee-id="currentUserId"
        :users-by-id="workspace.usersById"
        :submit="actions.submitTask"
        @close="actions.closeTaskForm"
      />

      <ProjectFormDialog
        :open="projectDialog.open"
        :project="project"
        :existing-projects="workspace.projects"
        :users="workspace.people"
        :current-user-id="currentUserId"
        :submit="saveProject"
        @close="projectDialog.open = false"
      />
    </template>
  </div>
</template>

<style scoped>
.board-page__header-skeleton {
  display: grid;
  gap: var(--space-2);
  margin-bottom: var(--space-6);
}

.breadcrumb {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.breadcrumb [aria-current='page'] {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.board-page__title {
  display: inline-flex;
  align-items: center;
  gap: var(--space-3);
}

.project-mark {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  border-radius: var(--radius-md);
  color: #fff;
  font-size: var(--text-lg);
  font-weight: var(--weight-bold);
  letter-spacing: 0;
}

.board-page__members {
  margin-right: var(--space-2);
}

.board-page__state {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

.board-page__hint {
  margin-top: var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

@media (max-width: 639px) {
  .board-page__members {
    display: none;
  }
}
</style>
