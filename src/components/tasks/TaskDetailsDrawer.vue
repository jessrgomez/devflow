<script setup>
/*
 * Side panel with everything about one task. Status can be changed right
 * here (the keyboard/touch alternative to drag and drop); other fields are
 * edited through the task form.
 */
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import SyncBadge from '@/components/base/SyncBadge.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import TaskDevelopment from './TaskDevelopment.vue'
import TaskHandoff from './TaskHandoff.vue'
import TaskDueDate from './TaskDueDate.vue'
import TaskPriority from './TaskPriority.vue'
import TaskTypeIcon from './TaskTypeIcon.vue'
import { TASK_STATUSES, getTypeMeta } from '@/constants/taskMeta.js'
import { formatRelativeTime } from '@/utils/dates.js'
import { useAuthStore } from '@/stores/authStore.js'
import RelatedMeetings from '@/components/meetings/RelatedMeetings.vue'
import { IS_DEMO } from '@/demo/demoMode.js'

// Release & development and the discussion link: only with Releases and Team Chat in this project.
const auth = useAuthStore()

const props = defineProps({
  open: { type: Boolean, default: false },
  /** The task, or null if the key in the URL didn't match anything. */
  task: { type: Object, default: null },
  taskKey: { type: String, default: '' },
  project: { type: Object, default: null },
  usersById: { type: Object, default: () => ({}) },
  /** Shows an "Open in project" link (used on My Tasks). */
  showProjectLink: { type: Boolean, default: false },
  savingStatus: { type: Boolean, default: false },
  /** { tone: 'success' | 'error', message } shown under the status field. */
  feedback: { type: Object, default: null },
  /** Set when the person's role can't change this task: the reason to show. */
  readOnlyReason: { type: String, default: '' },
  /** (status) => '' or why the task can't move there now (the development flow, TaskWorkflow). */
  statusDenial: { type: Function, default: () => '' },
})

const emit = defineEmits(['close', 'edit', 'change-status'])

const assignee = computed(() => (props.task?.assigneeId ? props.usersById[props.task.assigneeId] : null))
const reporter = computed(() => (props.task?.reporterId ? props.usersById[props.task.reporterId] : null))
const assigneeIsMember = computed(
  () => !assignee.value || Boolean(props.project?.memberIds.includes(assignee.value.id)),
)
const discussionLink = computed(() =>
  props.project && props.task
    ? { name: 'chat-ticket', params: { projectKey: props.project.key, taskKey: props.task.key } }
    : null,
)
// Statuses the person can't move the task to are shown but not offered; when there's none,
// the next step's reason says who it's waiting for.
const isBlocked = (statusKey) => statusKey !== props.task?.status && Boolean(props.statusDenial(statusKey))
const waitingReason = computed(() => {
  if (!props.task || props.task.type === 'bug') return ''
  const others = TASK_STATUSES.filter((status) => status.key !== props.task.status)
  if (others.some((status) => !isBlocked(status.key))) return ''
  const index = TASK_STATUSES.findIndex((status) => status.key === props.task.status)
  const next = TASK_STATUSES[index + 1] ?? TASK_STATUSES[index - 1]
  return next ? props.statusDenial(next.key) : ''
})

// Android app: commits, the discussion and the project board need the server, and a task saved only
// on this phone (a draft) has none of them yet.
const serverOnly = computed(() => !auth.isOffline && !props.task?.localDraft)

// Bugs move through the bug workflow (Issues & Bugs), not the status menu.
const isBug = computed(() => props.task?.type === 'bug')
const bugLink = computed(() => (isBug.value ? { name: 'bug', params: { bugKey: props.task.key } } : null))
const projectBoardLink = computed(() =>
  props.project && props.task
    ? { name: 'project-board', params: { projectKey: props.project.key }, query: { task: props.task.key } }
    : null,
)
</script>

<template>
  <BaseDialog
    :open="open"
    variant="sheet"
    :title="task ? task.title : 'Task not found'"
    @close="emit('close')"
  >
    <template v-if="task" #eyebrow>
      <p class="details__eyebrow">
        <TaskTypeIcon :type="task.type" :size="14" />
        <span class="task-key">{{ task.localDraft ? 'Draft' : task.key }}</span>
        <template v-if="project">· {{ project.name }}</template>
      </p>
    </template>

    <template v-if="task">
      <p v-if="task.pendingSync" class="form-alert form-alert--info details__pending" role="status">
        <AppIcon name="clock" :size="16" />
        <span v-if="task.localDraft">
          <strong>Saved on this phone.</strong> This task hasn’t been sent to the server yet, so it has no key.
        </span>
        <span v-else>Changes to this task are saved on this device and haven’t been sent to the server yet.</span>
        <SyncBadge :entity-id="task.id" pending />
      </p>

      <div class="details__status">
        <label for="task-details-status" class="field-legend">Status</label>
        <select
          id="task-details-status"
          class="form-control"
          :value="task.status"
          :disabled="savingStatus || Boolean(readOnlyReason) || isBug"
          aria-describedby="task-details-status-feedback"
          @change="emit('change-status', { task, status: $event.target.value })"
        >
          <option
            v-for="status in TASK_STATUSES"
            :key="status.key"
            :value="status.key"
            :disabled="isBlocked(status.key)"
          >
            {{ status.label }}
          </option>
        </select>
        <p
          id="task-details-status-feedback"
          class="details__feedback"
          :class="feedback ? `details__feedback--${feedback.tone}` : ''"
          aria-live="polite"
        >
          <template v-if="savingStatus">Saving…</template>
          <template v-else-if="feedback">{{ feedback.message }}</template>
          <template v-else-if="readOnlyReason">{{ readOnlyReason }}</template>
          <template v-else-if="waitingReason">{{ waitingReason }}</template>
          <template v-else-if="isBug">Bugs move through triage, the fix and QA on their page.</template>
        </p>
        <RouterLink v-if="bugLink" :to="bugLink" class="btn btn--secondary btn--sm details__bug-link">
          <AppIcon name="bug" :size="14" />
          Open in Issues &amp; Bugs
        </RouterLink>
      </div>

      <dl class="details__grid">
        <div>
          <dt>Priority</dt>
          <dd><TaskPriority :priority="task.priority" /></dd>
        </div>
        <div>
          <dt>Assignee</dt>
          <dd class="details__person">
            <BaseAvatar :user="assignee" :size="22" decorative />
            {{ assignee?.name ?? 'Unassigned' }}
            <span v-if="!assigneeIsMember" class="details__muted">(not on this project)</span>
          </dd>
        </div>
        <div>
          <dt>Due date</dt>
          <dd>
            <TaskDueDate v-if="task.dueDate" :due-date="task.dueDate" />
            <span v-else class="details__muted">No due date</span>
          </dd>
        </div>
        <div>
          <dt>Story points</dt>
          <dd>{{ task.storyPoints ?? '—' }}</dd>
        </div>
        <div>
          <dt>Type</dt>
          <dd>{{ getTypeMeta(task.type).label }}</dd>
        </div>
        <div>
          <dt>Sprint</dt>
          <dd>{{ task.sprintId ? 'Current sprint' : 'Backlog' }}</dd>
        </div>
        <div>
          <dt>Reporter</dt>
          <dd>{{ reporter?.name ?? '—' }}</dd>
        </div>
        <div>
          <dt>Last updated</dt>
          <dd>
            <time :datetime="task.updatedAt">{{ formatRelativeTime(task.updatedAt) }}</time>
          </dd>
        </div>
      </dl>

      <section class="details__section" aria-labelledby="task-details-description">
        <h3 id="task-details-description" class="details__section-title">Description</h3>
        <p v-if="task.description" class="details__description">{{ task.description }}</p>
        <p v-else class="details__muted">No description yet.</p>
      </section>

      <TaskHandoff
        v-if="serverOnly && !isBug"
        :task="task"
        :users-by-id="usersById"
        :can-edit="!readOnlyReason"
        :can-see-git-links="auth.canIn(task.projectId, 'releases.view')"
        class="details__section"
      />

      <TaskDevelopment
        v-if="serverOnly && project && auth.canIn(task.projectId, 'releases.view')"
        :task="task"
        :project-key="project.key"
        class="details__section"
      />

      <section
        v-if="serverOnly && auth.canIn(task.projectId, 'chat.view')"
        class="details__section"
        aria-labelledby="task-details-discussion"
      >
        <h3 id="task-details-discussion" class="details__section-title">Discussion</h3>
        <p class="details__muted">
          Talk this task through in Team Chat. The assignee and anyone you @mention are notified.
        </p>
        <RouterLink v-if="discussionLink" :to="discussionLink" class="btn btn--secondary btn--sm details__discuss">
          <AppIcon name="message" :size="14" />
          Open discussion
        </RouterLink>
      </section>

      <section
        v-if="serverOnly && !IS_DEMO && project && auth.canIn(task.projectId, 'meetings.view')"
        class="details__section"
        aria-labelledby="task-details-meetings"
      >
        <h3 id="task-details-meetings" class="details__section-title">Related meetings</h3>
        <RelatedMeetings :task-id="task.id" :project-key="project.key" />
      </section>

      <p v-if="isBug" class="details__note">
        <AppIcon name="bug" :size="14" />
        Severity, steps to reproduce, attachments, QA results and the history are on the bug’s page.
      </p>
    </template>

    <StateMessage
      v-else
      compact
      icon="search"
      :title="`We couldn't find ${taskKey || 'that task'}`"
      description="It may belong to another board, or the link may be out of date."
    />

    <template v-if="task" #footer>
      <RouterLink
        v-if="serverOnly && showProjectLink && projectBoardLink"
        :to="projectBoardLink"
        class="btn btn--secondary"
      >
        <AppIcon name="external-link" :size="14" />
        Open in project
      </RouterLink>
      <button v-if="!readOnlyReason" type="button" class="btn btn--primary" @click="emit('edit', task)">
        <AppIcon name="pencil" :size="14" />
        Edit task
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.details__eyebrow {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: var(--space-1);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.details__status {
  max-width: 260px;
}

.details__pending {
  margin-bottom: var(--space-4);
}

.details__feedback {
  min-height: 1.4em;
  margin-top: 6px;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.details__feedback--success {
  color: var(--tone-teal-fg);
}

.details__feedback--error {
  color: var(--tone-red-fg);
}

.details__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-4) var(--space-5);
  margin: var(--space-4) 0 0;
  padding: var(--space-4) 0;
  border-top: 1px solid var(--color-border);
  border-bottom: 1px solid var(--color-border);
}

.details__grid dt {
  margin-bottom: 4px;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.details__grid dd {
  margin: 0;
  color: var(--color-text);
}

.details__person {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.details__muted {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.details__section {
  margin-top: var(--space-5);
}

.details__section-title {
  margin-bottom: var(--space-2);
  font-size: var(--text-md);
}

.details__description {
  color: var(--color-gray-700);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.details__discuss {
  margin-top: var(--space-3);
}

.details__bug-link {
  justify-self: start;
  margin-top: var(--space-2);
}

.details__note {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-6);
  padding: var(--space-3);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}
</style>
