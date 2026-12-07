<script setup>
/*
 * Create or edit a task. Validation runs on submit, then live while the
 * user fixes errors. `submit` is an async function from the parent that
 * receives { projectId, ...fields }, saves, and throws on failure.
 */
import { computed, nextTick, reactive, ref, useId, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import FormField from '@/components/base/FormField.vue'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { TASK_PRIORITIES, TASK_STATUSES, TASK_TYPES } from '@/constants/taskMeta.js'
import { useAuthStore } from '@/stores/authStore.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { PENDING_MESSAGES } from '@/offline/taskChanges.js'
import { NEW_TASK_STATUSES } from '@/utils/taskWorkflow.js'
import { allowedAssignees, canBeGivenWork, isAssigneeLocked } from '@/utils/permissions.js'
import {
  STORY_POINT_OPTIONS,
  TASK_DESCRIPTION_MAX,
  TASK_TITLE_MAX,
  toTaskPayload,
  validateTaskForm,
} from '@/utils/taskValidation.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  /** Set to edit an existing task; null to create one. */
  task: { type: Object, default: null },
  /** Projects the task can belong to. */
  projects: { type: Array, default: () => [] },
  /** When set, the project is fixed and the project field is hidden. */
  lockedProjectId: { type: String, default: null },
  defaultProjectId: { type: String, default: null },
  /** Pre-selected assignee for new tasks (if they're on the project). */
  defaultAssigneeId: { type: String, default: null },
  usersById: { type: Object, default: () => ({}) },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

// Ids unique to this form: it can be on a page twice (a meeting's related work, and its minutes).
const uid = useId()
const ids = Object.fromEntries(
  ['form', 'project', 'title', 'type', 'priority', 'status', 'assignee', 'due-date', 'story-points', 'description'].map(
    (name) => [name, `task-${name}-${uid}`],
  ),
)

// Used to focus the first field with an error after a failed submit.
const FIELD_ELEMENT_IDS = {
  projectId: ids.project,
  title: ids.title,
  type: ids.type,
  priority: ids.priority,
  status: ids.status,
  assigneeId: ids.assignee,
  dueDate: ids['due-date'],
  description: ids.description,
}

const isEdit = computed(() => Boolean(props.task))
// A bug's status follows the bug workflow, and a task can't become a bug or stop being one
// once saved (the API refuses both). New bugs start in To do.
const isSavedBug = computed(() => props.task?.type === 'bug')
const statusLocked = computed(() => isSavedBug.value || (!isEdit.value && form.type === 'bug'))
const form = reactive({
  projectId: '',
  title: '',
  description: '',
  type: 'task',
  status: 'todo',
  priority: 'medium',
  assigneeId: '',
  dueDate: '',
  storyPoints: '',
})
const errors = ref({})
const submitted = ref(false)
const saving = ref(false)
const saveError = ref('')
const initialSnapshot = ref('')

const isDirty = computed(() => JSON.stringify(form) !== initialSnapshot.value)
const selectedProject = computed(() => props.projects.find((project) => project.id === form.projectId) ?? null)
const memberIds = computed(() => selectedProject.value?.memberIds ?? [])

// The development flow (TaskWorkflow): new tasks start in To do or In progress; an edit offers the
// statuses this person may move the task to now. The API checks the same.
const perms = usePermissions(selectedProject)
function statusBlocked(statusKey) {
  if (statusLocked.value) return false
  if (!isEdit.value) return !NEW_TASK_STATUSES.includes(statusKey)
  return statusKey !== props.task.status && Boolean(perms.moveDenial(props.task, statusKey, selectedProject.value))
}

// Assigning work to someone else needs tasks.assign (bugs.assign for a bug) in the project (the API checks the same).
const auth = useAuthStore()
const assignRule = computed(() => ({
  canAssignOthers: auth.canIn(
    form.projectId,
    form.type === 'bug' ? PROJECT_PERMISSIONS.ASSIGN_BUGS : PROJECT_PERMISSIONS.ASSIGN_TASKS,
  ),
  userId: auth.user?.id,
  currentAssigneeId: props.task?.assigneeId ?? null,
}))
// Android app, offline: saved on the phone only (useLocalTasks). The assignee stays as it is (the
// server checks project membership), and bugs are reported in Issues & Bugs (it works offline too).
const offline = computed(() => auth.isOffline)
const assigneeLocked = computed(() => offline.value || isAssigneeLocked(assignRule.value))
const assigneeHint = computed(() => {
  if (offline.value) return PENDING_MESSAGES.assigneeOffline
  return assignRule.value.canAssignOthers || !form.projectId
    ? ''
    : 'Only the project’s Project Manager, Team Lead or Tech Lead can assign work to someone else.'
})

// Members of the chosen project, plus the current assignee if they've since left it.
// Removed accounts can't be picked (the API refuses them), except as the task's current assignee.
const assigneeOptions = computed(() => allowedAssignees(memberAssigneeOptions.value, assignRule.value))
const memberAssigneeOptions = computed(() => {
  const currentAssigneeId = props.task?.assigneeId
  const ids = [...memberIds.value]
  if (currentAssigneeId && !ids.includes(currentAssigneeId)) ids.push(currentAssigneeId)
  return ids
    .map((id) => props.usersById[id])
    .filter((user) => user && ((!user.removed && user.active !== false && canBeGivenWork(user)) || user.id === currentAssigneeId))
    .map((user) => {
      let label = user.name
      if (user.removed) label = `${user.name} (removed)`
      else if (user.active === false) label = `${user.name} (deactivated)`
      else if (!memberIds.value.includes(user.id)) label = `${user.name} (not on this project)`
      return { value: user.id, label }
    })
})

function today() {
  const now = new Date()
  const month = String(now.getMonth() + 1).padStart(2, '0')
  const day = String(now.getDate()).padStart(2, '0')
  return `${now.getFullYear()}-${month}-${day}`
}

function resetForm() {
  const task = props.task
  if (task) {
    Object.assign(form, {
      projectId: task.projectId,
      title: task.title,
      description: task.description ?? '',
      type: task.type,
      status: task.status,
      priority: task.priority,
      assigneeId: task.assigneeId ?? '',
      dueDate: task.dueDate ?? '',
      storyPoints: task.storyPoints == null ? '' : String(task.storyPoints),
    })
  } else {
    const projectId = props.lockedProjectId ?? props.defaultProjectId ?? props.projects[0]?.id ?? ''
    const project = props.projects.find((item) => item.id === projectId)
    const assigneeId = project?.memberIds.includes(props.defaultAssigneeId) ? props.defaultAssigneeId : ''
    Object.assign(form, {
      projectId,
      title: '',
      description: '',
      type: 'task',
      status: 'todo',
      priority: 'medium',
      assigneeId,
      dueDate: '',
      storyPoints: '',
    })
  }
  errors.value = {}
  submitted.value = false
  saveError.value = ''
  initialSnapshot.value = JSON.stringify(form)
}

watch(
  () => props.open,
  (open) => {
    if (open) resetForm()
  },
  { immediate: true },
)

// Switching project (new tasks only) clears an assignee who isn't on the new project.
watch(
  () => form.projectId,
  () => {
    if (isEdit.value || !form.assigneeId) return
    if (!memberIds.value.includes(form.assigneeId)) form.assigneeId = ''
  },
)

// A new bug needs bugs.create in the chosen project (the role permissions may not give it there).
const canReportBugs = computed(() => !offline.value && perms.canIn(PROJECT_PERMISSIONS.CREATE_BUGS))
watch(canReportBugs, (allowed) => {
  if (!allowed && !isEdit.value && form.type === 'bug') form.type = 'task'
})

// Choosing Bug for a new task puts it in To do (Open).
watch(
  () => form.type,
  (type) => {
    if (!isEdit.value && type === 'bug') form.status = 'todo'
  },
)

function validate() {
  return validateTaskForm(form, {
    isNew: !isEdit.value,
    allowedAssigneeIds: assigneeOptions.value.map((option) => option.value),
  })
}

watch(
  form,
  () => {
    if (submitted.value) errors.value = validate()
  },
  { deep: true },
)

async function handleSubmit() {
  if (saving.value) return // a second submit while the first is saving would save twice
  submitted.value = true
  errors.value = validate()

  const firstInvalidField = Object.keys(FIELD_ELEMENT_IDS).find((field) => errors.value[field])
  if (firstInvalidField) {
    await nextTick()
    document.getElementById(FIELD_ELEMENT_IDS[firstInvalidField])?.focus()
    return
  }

  saving.value = true
  saveError.value = ''
  try {
    await props.submit({ projectId: form.projectId, ...toTaskPayload(form) })
    initialSnapshot.value = JSON.stringify(form)
    emit('close')
  } catch (err) {
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

const confirmDiscard = useDiscardConfirm()

async function confirmClose() {
  if (saving.value) return false
  return !isDirty.value || (await confirmDiscard('Discard your changes to this task?'))
}

async function cancel() {
  if (await confirmClose()) emit('close')
}
</script>

<template>
  <BaseDialog
    :open="open"
    :title="isEdit ? (task.localDraft ? 'Edit draft' : `Edit ${task.key}`) : 'New task'"
    size="lg"
    :before-close="confirmClose"
    @close="emit('close')"
  >
    <form :id="ids.form" novalidate @submit.prevent="handleSubmit">
      <p class="form-required-note">Fields marked <span aria-hidden="true">*</span> are required.</p>

      <div v-if="offline" class="form-alert form-alert--info" role="status">
        <AppIcon name="wifi-off" :size="16" />
        <span>You’re offline: this is saved on this phone only, and isn’t sent to the server yet.</span>
      </div>

      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <fieldset class="form-fieldset" :disabled="saving">
        <div class="form-grid form-grid--2">
          <FormField
            v-if="!lockedProjectId"
            :id="ids.project"
            label="Project"
            :hint="isEdit ? 'Moving tasks between projects isn’t supported yet.' : ''"
            :error="errors.projectId"
            required
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <select
                :id="ids.project"
                v-model="form.projectId"
                class="form-control"
                :disabled="isEdit"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                aria-required="true"
              >
                <option value="" disabled>Choose a project</option>
                <option v-for="project in projects" :key="project.id" :value="project.id">
                  {{ project.name }} ({{ project.key }})
                </option>
              </select>
            </template>
          </FormField>

          <FormField
            :id="ids.title"
            label="Title"
            :hint="`${form.title.trim().length} / ${TASK_TITLE_MAX} characters`"
            :error="errors.title"
            required
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <input
                :id="ids.title"
                v-model="form.title"
                class="form-control"
                type="text"
                autocomplete="off"
                autofocus
                placeholder="What needs to be done?"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                aria-required="true"
              />
            </template>
          </FormField>

          <FormField
            :id="ids.type"
            label="Type"
            :hint="isEdit ? (isSavedBug ? 'A bug stays a bug.' : 'Report bugs in Issues & Bugs.') : ''"
            :error="errors.type"
            required
          >
            <template #default="{ describedBy, invalid }">
              <select
                :id="ids.type"
                v-model="form.type"
                class="form-control"
                :disabled="isEdit"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              >
                <option
                  v-for="type in TASK_TYPES"
                  :key="type.key"
                  :value="type.key"
                  :disabled="type.key === 'bug' && (isEdit ? !isSavedBug : !canReportBugs)"
                >
                  {{ type.label }}
                </option>
              </select>
            </template>
          </FormField>

          <FormField :id="ids.priority" label="Priority" :error="errors.priority" required>
            <template #default="{ describedBy, invalid }">
              <select
                :id="ids.priority"
                v-model="form.priority"
                class="form-control"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              >
                <option v-for="priority in TASK_PRIORITIES" :key="priority.key" :value="priority.key">
                  {{ priority.label }}
                </option>
              </select>
            </template>
          </FormField>

          <FormField
            :id="ids.status"
            label="Status"
            :hint="statusLocked ? 'Bugs move through the bug workflow in Issues & Bugs.' : ''"
            :error="errors.status"
            required
          >
            <template #default="{ describedBy, invalid }">
              <select
                :id="ids.status"
                v-model="form.status"
                class="form-control"
                :disabled="statusLocked"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              >
                <option
                  v-for="status in TASK_STATUSES"
                  :key="status.key"
                  :value="status.key"
                  :disabled="statusBlocked(status.key)"
                >
                  {{ status.label }}
                </option>
              </select>
            </template>
          </FormField>

          <FormField
            :id="ids.assignee"
            label="Assignee"
            :hint="assigneeHint"
            :error="errors.assigneeId"
          >
            <template #default="{ describedBy, invalid }">
              <select
                :id="ids.assignee"
                v-model="form.assigneeId"
                class="form-control"
                :disabled="!form.projectId || assigneeLocked"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              >
                <option value="">Unassigned</option>
                <option v-for="option in assigneeOptions" :key="option.value" :value="option.value">
                  {{ option.label }}
                </option>
              </select>
            </template>
          </FormField>

          <FormField :id="ids['due-date']" label="Due date" :error="errors.dueDate">
            <template #default="{ describedBy, invalid }">
              <input
                :id="ids['due-date']"
                v-model="form.dueDate"
                class="form-control"
                type="date"
                :min="isEdit ? undefined : today()"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField :id="ids['story-points']" label="Story points">
            <template #default="{ describedBy }">
              <select
                :id="ids['story-points']"
                v-model="form.storyPoints"
                class="form-control"
                :aria-describedby="describedBy"
              >
                <option value="">Not estimated</option>
                <option v-for="points in STORY_POINT_OPTIONS" :key="points" :value="String(points)">
                  {{ points }}
                </option>
              </select>
            </template>
          </FormField>

          <FormField
            :id="ids.description"
            label="Description"
            :hint="`${form.description.length} / ${TASK_DESCRIPTION_MAX} characters`"
            :error="errors.description"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <textarea
                :id="ids.description"
                v-model="form.description"
                class="form-control"
                rows="5"
                placeholder="Context, acceptance criteria, links…"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>
        </div>
      </fieldset>
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="cancel">Cancel</button>
      <button type="submit" :form="ids.form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Saving…' : offline ? 'Save on this phone' : isEdit ? 'Save changes' : 'Create task' }}
      </button>
    </template>
  </BaseDialog>
</template>
