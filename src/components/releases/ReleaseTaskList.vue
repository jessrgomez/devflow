<script setup>
/*
 * The tasks planned into a release: status, assignee, and the pull requests and
 * commits that mention them. Unfinished work first.
 */
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import TaskStatusBadge from '@/components/tasks/TaskStatusBadge.vue'
import TaskTypeIcon from '@/components/tasks/TaskTypeIcon.vue'
import { TASK_STATUSES } from '@/constants/taskMeta.js'

const props = defineProps({
  tasks: { type: Array, required: true },
  gitLinks: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  projectKey: { type: String, required: true },
  /** Shows "Add tasks" and "Remove" (planned releases, people who can work in the project). */
  editable: { type: Boolean, default: false },
  /** Task ids being removed right now. */
  busyIds: { type: Array, default: () => [] },
})

const emit = defineEmits(['add', 'remove'])

const STATUS_ORDER = Object.fromEntries(TASK_STATUSES.map((status, index) => [status.key, index]))

const rows = computed(() =>
  [...props.tasks]
    .sort((a, b) => (a.status === 'done') - (b.status === 'done') || STATUS_ORDER[a.status] - STATUS_ORDER[b.status])
    .map((task) => {
      const links = props.gitLinks.filter((link) => link.taskId === task.id)
      const pullRequests = links.filter((link) => link.kind === 'pull_request')
      return {
        task,
        assignee: task.assigneeId ? props.usersById[task.assigneeId] : null,
        openPulls: pullRequests.filter((link) => link.state === 'open').length,
        mergedPulls: pullRequests.filter((link) => link.state === 'merged').length,
        commits: links.filter((link) => link.kind === 'commit').length,
      }
    }),
)

const plural = (count, word) => `${count} ${word}${count === 1 ? '' : 's'}`
</script>

<template>
  <BasePanel title="Tasks" :subtitle="`${tasks.length} planned into this release`" flush>
    <template v-if="editable" #actions>
      <button type="button" class="btn btn--secondary btn--sm" @click="emit('add')">
        <AppIcon name="plus" :size="16" />
        Add tasks
      </button>
    </template>

    <StateMessage
      v-if="tasks.length === 0"
      compact
      icon="check-square"
      title="No tasks yet"
      :description="editable ? 'Add the tasks that should ship in this release.' : 'Nothing is planned into this release.'"
      class="release-tasks__empty"
    />
    <ul v-else role="list" class="release-tasks">
      <li v-for="row in rows" :key="row.task.id" class="release-task">
        <TaskTypeIcon :type="row.task.type" />
        <div class="release-task__main">
          <p class="release-task__title">
            <TaskKeyLink :task="row.task" :project-key="projectKey" />
            <span>{{ row.task.title }}</span>
          </p>
          <p class="release-task__meta">
            <TaskStatusBadge :status="row.task.status" />
            <span v-if="row.openPulls" class="release-task__git" :title="`${plural(row.openPulls, 'open pull request')}`">
              <AppIcon name="git-pull-request" :size="14" /> {{ plural(row.openPulls, 'open PR') }}
            </span>
            <span v-if="row.mergedPulls" class="release-task__git is-merged">
              <AppIcon name="git-merge" :size="14" /> {{ row.mergedPulls }} merged
            </span>
            <span v-if="row.commits" class="release-task__git">
              <AppIcon name="git-commit" :size="14" /> {{ plural(row.commits, 'commit') }}
            </span>
          </p>
        </div>
        <BaseAvatar :user="row.assignee" :size="26" show-tooltip />
        <button
          v-if="editable"
          type="button"
          class="icon-btn"
          :aria-label="`Remove ${row.task.key} from this release`"
          :title="`Remove ${row.task.key} from this release`"
          :disabled="busyIds.includes(row.task.id)"
          @click="emit('remove', row.task)"
        >
          <AppIcon name="close" :size="16" />
        </button>
      </li>
    </ul>
  </BasePanel>
</template>

<style scoped>
.release-tasks__empty {
  padding: var(--space-6) var(--space-4);
}

.release-task {
  display: grid;
  grid-template-columns: 16px 1fr auto auto;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-top: 1px solid var(--color-border);
}

.release-task:first-child {
  border-top: 0;
}

.release-task__main {
  min-width: 0;
}

.release-task__title {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  font-weight: var(--weight-medium);
}

.release-task__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  margin-top: var(--space-1);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
}

.release-task__git {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.release-task__git.is-merged {
  color: var(--tone-violet-fg);
}
</style>
