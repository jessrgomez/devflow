<script setup>
/*
 * "Related Tasks & Issues" on an opened meeting: the tasks, stories and bugs it's about, each opening
 * its own page (the board's task drawer, or the bug's page). Whoever may schedule meetings
 * (meetings.manage) links more and unlinks (after a confirmation: only the link goes). Bugs are
 * listed only for people who see Issues & Bugs (the API leaves them out otherwise). Updates live:
 * "meeting.work_items" for this meeting, and "task.saved" / "bug.saved" for a listed item (its status
 * or assignee changed). Not shown in demo mode (the parent decides).
 *
 * Android app (Step 1A): the list is kept on the phone, as it was listed (the items' metadata); offline
 * it's shown read-only with when it was saved on this phone (a local copy, never synced back), and
 * nothing can be linked, unlinked or created.
 *
 * Action items: "Create task" (whoever may also create tasks) opens the board's own new-task form; the
 * task is created as on the board (same rules) and then linked to the meeting.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import LinkWorkDialog from '@/components/meetings/LinkWorkDialog.vue'
import TaskFormDialog from '@/components/tasks/TaskFormDialog.vue'
import TaskDueDate from '@/components/tasks/TaskDueDate.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import TaskPriority from '@/components/tasks/TaskPriority.vue'
import TaskStatusBadge from '@/components/tasks/TaskStatusBadge.vue'
import TaskTypeIcon from '@/components/tasks/TaskTypeIcon.vue'
import OfflineNote from '@/components/meetings/OfflineNote.vue'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { offlineProblemOf, syncNoteOf, useMeetingsPageData, useSavedAsyncData } from '@/composables/useMeetingsPageData.js'
import { getBugStatusMeta, getSeverityMeta } from '@/constants/bugMeta.js'
import { linkMeetingWorkItems, unlinkMeetingWorkItem } from '@/services/meetingService.js'
import { createTask } from '@/services/taskService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useConfirmStore } from '@/stores/confirmStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { countLabel, groupWorkItems } from '@/utils/meetingWorkItems.js'

const props = defineProps({
  meeting: { type: Object, required: true },
  project: { type: Object, required: true },
  /** meetings.manage: link and unlink. */
  canManage: { type: Boolean, default: false },
  /** bugs.view: the "Link Issue / Bug" picker. */
  canSeeBugs: { type: Boolean, default: false },
  /** tasks.create: "Create task" (an action item, linked once created). */
  canCreateTasks: { type: Boolean, default: false },
})

const workspace = useWorkspaceStore()
const confirm = useConfirmStore()
const toast = useToastStore()

const auth = useAuthStore()
const pageData = useMeetingsPageData()
const data = useSavedAsyncData(
  () => props.meeting.id,
  () => pageData.loadWorkItems(props.meeting),
)
const items = computed(() => (Array.isArray(data.data.value) ? data.data.value : []))
const groups = computed(() => groupWorkItems(items.value))
const linkedIds = computed(() => items.value.map((item) => item.taskId))
const isLoading = computed(() => data.status.value === 'idle' || data.status.value === 'loading')
/** Linking, unlinking and creating need the server: never offline. */
const editable = computed(() => props.canManage && !props.meeting.cancelledAt && !auth.isOffline)

const syncNote = computed(() =>
  syncNoteOf(data.saved.value, 'Offline, read-only: the related work as it was listed then. Linking and unlinking need a connection.'),
)
const offlineProblem = computed(() =>
  data.status.value === 'error'
    ? offlineProblemOf(data.error.value, 'This meeting’s related work hasn’t been saved on this phone yet. Open the meeting once while online.')
    : null,
)
// Back online (or offline again): read again, from the server or the phone.
watch(
  () => auth.isOffline,
  () => data.refresh(),
)

useLiveEvents((event) => {
  if (event.type === 'resync') data.refreshSoon()
  if (event.type === 'meeting.work_items' && event.data?.meetingId === props.meeting.id) data.refreshSoon()
  if ((event.type === 'task.saved' || event.type === 'bug.saved') && linkedIds.value.includes(event.data?.id)) {
    data.refreshSoon()
  }
})

const dialog = reactive({ open: false, mode: 'tasks' })
function openPicker(mode) {
  if (!editable.value) return
  dialog.mode = mode
  dialog.open = true
}

function onLinked({ count }) {
  toast.success(`Linked ${countLabel(count, dialog.mode)} to “${props.meeting.title}”.`)
  data.refresh() // also clears an earlier load error, and wins over a refresh started before the link
}

/** Unlinks in progress (their buttons are disabled meanwhile). */
const unlinking = ref([])
const headingId = computed(() => `work-items-${props.meeting.id}`)

async function unlink(item) {
  if (!editable.value || unlinking.value.includes(item.taskId)) return
  const ok = await confirm.ask({
    title: `Unlink ${item.key} from “${props.meeting.title}”?`,
    message: 'Only the link is removed. The task stays as it is: its status, assignee, comments and history.',
    confirmLabel: 'Unlink',
    cancelLabel: 'Keep it',
    tone: 'danger',
  })
  if (!ok) return
  unlinking.value = [...unlinking.value, item.taskId]
  try {
    await unlinkMeetingWorkItem(props.meeting.id, item.taskId)
    toast.success(`Unlinked ${item.key}.`)
  } catch (err) {
    toast.error(err.message)
  } finally {
    unlinking.value = unlinking.value.filter((id) => id !== item.taskId)
  }
  await data.refresh()
  await nextTick()
  // Its button is gone: keep the focus in the section.
  document.getElementById(headingId.value)?.focus()
}

// ---------- Action items: a new task, created as on the board, then linked ----------
const taskForm = ref(false)
async function createActionItem({ projectId, ...fields }) {
  if (!editable.value) throw new Error('Creating a task needs a connection.')
  const created = await createTask(projectId, fields)
  try {
    await linkMeetingWorkItems(props.meeting.id, [created.id])
    toast.success(`Created ${created.key} and linked it to “${props.meeting.title}”.`)
  } catch (err) {
    toast.error(`Created ${created.key}, but couldn’t link it: ${err.message}`)
  }
  data.refresh()
  return created
}

const person = (id) => (id ? workspace.usersById[id] ?? null : null)
const members = computed(() => workspace.membersOf(props.project))
</script>

<template>
  <section class="work-items" :aria-labelledby="headingId">
    <div class="work-items__header">
      <h3 :id="headingId" class="work-items__title" tabindex="-1">Related Tasks &amp; Issues</h3>
      <div v-if="editable" class="work-items__actions">
        <button type="button" class="btn btn--secondary btn--sm" @click="openPicker('tasks')">
          <AppIcon name="plus" :size="14" />
          Link Task
        </button>
        <button v-if="canSeeBugs" type="button" class="btn btn--secondary btn--sm" @click="openPicker('bugs')">
          <AppIcon name="plus" :size="14" />
          Link Issue / Bug
        </button>
        <button v-if="canCreateTasks" type="button" class="btn btn--ghost btn--sm" @click="taskForm = true">
          <AppIcon name="plus" :size="14" />
          Create task
        </button>
      </div>
    </div>

    <OfflineNote v-if="syncNote && data.status.value === 'success'" :text="syncNote" />

    <div v-if="isLoading" class="work-items__groups" aria-busy="true" aria-label="Loading related work">
      <span v-for="n in 2" :key="n" class="skeleton" style="height: 44px; border-radius: 8px" />
    </div>
    <StateMessage
      v-else-if="offlineProblem"
      compact
      :icon="offlineProblem.icon"
      :title="offlineProblem.title"
      :description="offlineProblem.description"
    />
    <StateMessage
      v-else-if="data.status.value === 'error'"
      variant="error"
      compact
      title="Couldn’t load the related work"
      :description="data.error.value?.message"
      retryable
      @retry="data.reload()"
    />
    <p v-else-if="!items.length" class="work-items__empty">
      No tasks or issues linked yet.
      <template v-if="editable">Link the work this meeting is about, so it’s one click away.</template>
    </p>
    <div v-else class="work-items__groups">
      <div v-for="group in ['tasks', 'bugs']" v-show="groups[group].length" :key="group" class="work-items__group">
        <h4 class="work-items__group-title">
          {{ group === 'tasks' ? 'Tasks' : 'Issues & Bugs' }} ({{ groups[group].length }})
        </h4>
        <ul class="work-items__list">
          <li v-for="item in groups[group]" :key="item.taskId" class="work-item">
            <TaskTypeIcon :type="item.type" :size="16" class="work-item__type" />
            <div class="work-item__main">
              <p class="work-item__title">
                <TaskKeyLink :task="{ key: item.key, type: item.type }" :project-key="project.key" />
                <span>{{ item.title }}</span>
              </p>
              <p class="work-item__meta">
                <BaseBadge v-if="item.type === 'bug' && item.bugStatus" :tone="getBugStatusMeta(item.bugStatus).tone" dot>
                  {{ getBugStatusMeta(item.bugStatus).label }}
                </BaseBadge>
                <TaskStatusBadge v-else :status="item.status" />
                <BaseBadge v-if="item.severity" :tone="getSeverityMeta(item.severity).tone">
                  {{ getSeverityMeta(item.severity).label }}
                </BaseBadge>
                <TaskPriority :priority="item.priority" />
                <span class="work-item__person">
                  <BaseAvatar :user="person(item.assigneeId)" :size="18" decorative />
                  {{ person(item.assigneeId)?.name ?? 'Unassigned' }}
                </span>
                <TaskDueDate v-if="item.dueDate" :due-date="item.dueDate" />
              </p>
            </div>
            <button
              v-if="editable"
              type="button"
              class="icon-btn work-item__unlink"
              :aria-label="`Unlink ${item.key}`"
              title="Unlink from this meeting"
              :disabled="unlinking.includes(item.taskId)"
              @click="unlink(item)"
            >
              <AppIcon name="x-circle" :size="16" />
            </button>
          </li>
        </ul>
      </div>
    </div>

    <LinkWorkDialog
      v-if="editable"
      :open="dialog.open"
      :mode="dialog.mode"
      :meeting-id="meeting.id"
      :project="project"
      :linked-ids="linkedIds"
      :members="members"
      :users-by-id="workspace.usersById"
      @linked="onLinked"
      @close="dialog.open = false"
    />
    <TaskFormDialog
      v-if="editable && canCreateTasks"
      :open="taskForm"
      :projects="[project]"
      :locked-project-id="project.id"
      :default-assignee-id="auth.user?.id ?? null"
      :users-by-id="workspace.usersById"
      :submit="createActionItem"
      @close="taskForm = false"
    />
  </section>
</template>

<style scoped>
.work-items {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
  font-size: var(--text-sm);
}

.work-items__header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.work-items__title {
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.work-items__actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.work-items__empty {
  color: var(--color-text-muted);
}

.work-items__groups {
  display: grid;
  gap: var(--space-3);
}

.work-items__group-title {
  margin-bottom: var(--space-1);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.02em;
  text-transform: uppercase;
}

.work-items__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.work-item {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  min-width: 0;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.work-item__type {
  flex-shrink: 0;
  margin-top: 2px;
}

.work-item__main {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.work-item__title {
  display: flex;
  flex-wrap: wrap;
  gap: 0 var(--space-2);
  color: var(--color-text);
  font-weight: var(--weight-medium);
  overflow-wrap: anywhere;
}

.work-item__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
}

.work-item__person {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--color-text-secondary);
}

.work-item__unlink {
  flex-shrink: 0;
  margin: -6px -8px -6px 0;
}

@media (max-width: 559px) {
  .work-item__unlink {
    width: 44px;
    height: 44px;
  }
}
</style>
