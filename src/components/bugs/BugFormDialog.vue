<script setup>
/*
 * Report a bug or edit one. Validation runs on submit, then live while the user
 * fixes errors; errors the API finds are shown on their fields too. `submit` is an
 * async function from the parent that receives { projectId, values, files } (files
 * only for a new bug), saves, and throws on failure.
 *
 * There is no reporter or bug ID field: the API sets both (you, and the project's
 * next key such as WEB-153).
 *
 * Android app, offline (Step 6): the parent saves on the phone (useLocalBugs). The assignee stays as
 * it is (the server checks who is on the project), files wait for a connection, and the related
 * task is one saved on the phone (`fetchTasks`), and can't change on a bug already on the server.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import FormField from '@/components/base/FormField.vue'
import { BUG_ENVIRONMENTS, BUG_SEVERITIES } from '@/constants/bugMeta.js'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { BUG_MESSAGES } from '@/offline/bugChanges.js'
import { useAuthStore } from '@/stores/authStore.js'
import { allowedAssignees, canBeGivenWork, isAssigneeLocked } from '@/utils/permissions.js'
import { TASK_PRIORITIES } from '@/constants/taskMeta.js'
import { fetchProjectTasks } from '@/services/taskService.js'
import {
  BUG_BROWSER_MAX,
  BUG_RESULT_MAX,
  BUG_STEPS_MAX,
  bugFormValues,
  validateBugForm,
} from '@/utils/bugValidation.js'
import { formatFileSize } from '@/utils/evidence.js'
import { EVIDENCE_ACCEPT, EVIDENCE_MAX_ITEMS, checkEvidenceFile } from '@/utils/testResultValidation.js'
import { TASK_TITLE_MAX } from '@/utils/taskValidation.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  /** The bug to edit (from the API), or null to report a new one. */
  bug: { type: Object, default: null },
  /** Projects a new bug can be reported in (those the user works in); for an edit, include the bug's project. */
  projects: { type: Array, default: () => [] },
  defaultProjectId: { type: String, default: null },
  usersById: { type: Object, default: () => ({}) },
  submit: { type: Function, required: true },
  /** The tasks a bug can name as related, for a project id (offline: the ones on the phone). */
  fetchTasks: { type: Function, default: fetchProjectTasks },
})

const emit = defineEmits(['close'])

// Used to focus the first field with an error after a failed submit.
const FIELD_ELEMENT_IDS = {
  projectId: 'bug-project',
  title: 'bug-title',
  severity: 'bug-severity',
  priority: 'bug-priority',
  stepsToReproduce: 'bug-steps',
  expectedResult: 'bug-expected',
  actualResult: 'bug-actual',
  environment: 'bug-environment',
  browserDevice: 'bug-browser',
  assigneeId: 'bug-assignee',
  relatedTaskId: 'bug-related',
  description: 'bug-description',
  files: 'bug-files',
}

const isEdit = computed(() => Boolean(props.bug))
const form = reactive({ projectId: '', ...bugFormValues() })
const files = ref([])
const errors = ref({})
const submitted = ref(false)
const saving = ref(false)
const saveError = ref('')
const initialSnapshot = ref('')
const fileInput = ref(null)

const isDirty = computed(() => JSON.stringify(form) !== initialSnapshot.value || files.value.length > 0)
const selectedProject = computed(() => props.projects.find((project) => project.id === form.projectId) ?? null)
const memberIds = computed(() => selectedProject.value?.memberIds ?? [])

// Assigning the bug to someone else needs bugs.assign in the project (the API checks the same).
const auth = useAuthStore()
const assignRule = computed(() => ({
  canAssignOthers: auth.canIn(form.projectId, PROJECT_PERMISSIONS.ASSIGN_BUGS),
  userId: auth.user?.id,
  currentAssigneeId: props.bug?.assigneeId ?? null,
}))
const offline = computed(() => auth.isOffline)
/** What changed in the form by itself when the connection did (see the watcher below). */
const notice = ref('')
const assigneeLocked = computed(() => offline.value || isAssigneeLocked(assignRule.value))
const assigneeHint = computed(() => {
  if (offline.value) return BUG_MESSAGES.assigneeOffline
  return assignRule.value.canAssignOthers || !form.projectId
    ? ''
    : 'Only the project’s Project Manager, Team Lead or Tech Lead can assign work to someone else.'
})
// A bug already on the server keeps its related task offline (the server checks the task).
const relatedLocked = computed(() => offline.value && isEdit.value && !props.bug?.localDraft)
const relatedHint = computed(() => {
  if (relatedLocked.value) return 'Changing the related task needs a connection: the server checks the task.'
  if (tasksStatus.value === 'error') return 'The project’s tasks couldn’t be loaded.'
  return offline.value ? 'A task saved on this phone (yours, and drafts).' : 'The story or task this bug affects.'
})
const assigneeOptions = computed(() => allowedAssignees(memberAssigneeOptions.value, assignRule.value))

// Members of the project, plus the current assignee if they've since left it.
const memberAssigneeOptions = computed(() => {
  const currentAssigneeId = props.bug?.assigneeId
  const ids = [...memberIds.value]
  if (currentAssigneeId && !ids.includes(currentAssigneeId)) ids.push(currentAssigneeId)
  return ids
    .map((id) => props.usersById[id])
    .filter((user) => user && ((!user.removed && user.active !== false && canBeGivenWork(user)) || user.id === currentAssigneeId))
    .map((user) => ({
      value: user.id,
      label: user.removed ? `${user.name} (removed)` : user.active === false ? `${user.name} (deactivated)` : user.name,
    }))
})

// ---------- Related task (the project's other tasks) ----------
const projectTasks = ref([])
const tasksStatus = ref('idle')

async function loadTasks(projectId) {
  projectTasks.value = []
  if (!projectId) return
  tasksStatus.value = 'loading'
  try {
    const tasks = await props.fetchTasks(projectId)
    if (projectId !== form.projectId) return
    projectTasks.value = tasks
    tasksStatus.value = 'success'
  } catch {
    if (projectId === form.projectId) tasksStatus.value = 'error'
  }
}

const relatedTaskOptions = computed(() => {
  const options = projectTasks.value
    .filter((task) => task.id !== props.bug?.id)
    .map((task) => ({ value: task.id, label: `${task.localDraft ? 'Draft' : task.key} · ${task.title}` }))
  // Keep the current related task selectable even before the list arrives.
  const current = props.bug?.relatedTask
  if (current && !options.some((option) => option.value === current.id)) {
    options.unshift({ value: current.id, label: `${current.key} · ${current.title}` })
  }
  return options
})

// ---------- Opening and validation ----------
function resetForm() {
  const projectId = props.bug?.projectId ?? props.defaultProjectId ?? props.projects[0]?.id ?? ''
  Object.assign(form, { projectId, ...bugFormValues(props.bug) })
  files.value = []
  errors.value = {}
  submitted.value = false
  saveError.value = ''
  notice.value = ''
  initialSnapshot.value = JSON.stringify(form)
  loadTasks(projectId)
}

watch(
  () => props.open,
  (open) => {
    if (open) resetForm()
  },
  { immediate: true },
)

// Another project (new bugs only): its tasks, and an assignee who is on it.
watch(
  () => form.projectId,
  (projectId, previous) => {
    if (isEdit.value || projectId === previous || !props.open) return
    if (form.assigneeId && !memberIds.value.includes(form.assigneeId)) form.assigneeId = ''
    form.relatedTaskId = ''
    loadTasks(projectId)
  },
)

// Android app, going offline or back online with the form open: what was typed stays. The tasks
// to pick from change (the server's or the phone's); the assignee and a server bug's related task
// go back to what they were (they can't change offline), and a related task that isn't among the
// new choices is cleared. `notice` says so.
watch(offline, async (isOffline) => {
  if (!props.open) return
  const changed = []
  const originalAssignee = props.bug?.assigneeId ?? ''
  if (isOffline && form.assigneeId !== originalAssignee) {
    form.assigneeId = originalAssignee
    changed.push('the assignee')
  }
  const originalRelated = props.bug?.relatedTask?.id ?? props.bug?.relatedTaskId ?? ''
  if (relatedLocked.value && form.relatedTaskId !== originalRelated) {
    form.relatedTaskId = originalRelated
    changed.push('the related task')
  }
  const projectId = form.projectId
  await loadTasks(projectId)
  if (projectId === form.projectId && form.relatedTaskId && form.relatedTaskId !== originalRelated
    && !relatedTaskOptions.value.some((option) => option.value === form.relatedTaskId)) {
    form.relatedTaskId = ''
    changed.push('the related task')
  }
  notice.value = changed.length
    ? `${isOffline ? 'You’re offline now' : 'You’re back online'}: ${[...new Set(changed)].join(' and ')} went back, as ${isOffline ? 'it needs a connection' : 'the task isn’t on the server yet'}.`
    : ''
})

function validate() {
  const result = validateBugForm(form, {
    before: props.bug,
    allowedAssigneeIds: assigneeOptions.value.map((option) => option.value),
  })
  if (!form.projectId) result.projectId = 'Choose a project.'
  const fileProblem = fileProblems()
  if (fileProblem) result.files = fileProblem
  return result
}

watch(
  [form, files],
  () => {
    if (submitted.value) errors.value = validate()
  },
  { deep: true },
)

// ---------- Files (new bugs; an existing bug's page has its own upload) ----------
function fileProblems() {
  // Chosen before going offline: kept in the form, never dropped without a word.
  if (offline.value && files.value.length) return `${BUG_MESSAGES.attachmentsOffline} Or remove the files to save the report on this phone.`
  if (files.value.length > EVIDENCE_MAX_ITEMS) return `Attach up to ${EVIDENCE_MAX_ITEMS} files at a time.`
  for (const file of files.value) {
    const problem = checkEvidenceFile(file)
    if (problem) return problem
  }
  return ''
}

function addFiles(event) {
  files.value = [...files.value, ...event.target.files]
  event.target.value = ''
}

function removeFile(index) {
  files.value = files.value.filter((_, position) => position !== index)
}

// ---------- Saving ----------
async function handleSubmit() {
  if (saving.value) return // a second submit while the first is saving would save twice
  submitted.value = true
  errors.value = validate()
  // Checked before anything is awaited: a second tap right after this one must find `saving` set.
  if (Object.keys(FIELD_ELEMENT_IDS).some((name) => errors.value[name])) {
    focusFirstError()
    return
  }

  saving.value = true
  saveError.value = ''
  try {
    await props.submit({ projectId: form.projectId, values: { ...form }, files: files.value })
    initialSnapshot.value = JSON.stringify(form)
    files.value = []
    emit('close')
  } catch (err) {
    errors.value = { ...errors.value, ...(err?.errors ?? {}) }
    saveError.value = err?.message || 'Something went wrong. Please try again.'
    focusFirstError()
  } finally {
    saving.value = false
  }
}

/** Focuses the first field with an error; true if there was one. */
async function focusFirstError() {
  const field = Object.keys(FIELD_ELEMENT_IDS).find((name) => errors.value[name])
  if (!field) return false
  await nextTick()
  document.getElementById(FIELD_ELEMENT_IDS[field])?.focus()
  return true
}

const confirmDiscard = useDiscardConfirm()

async function confirmClose() {
  if (saving.value) return false
  return !isDirty.value || (await confirmDiscard(isEdit.value ? 'Discard your changes to this bug?' : 'Discard this bug report?'))
}

async function cancel() {
  if (await confirmClose()) emit('close')
}

const counter = (value, max) => `${value.trim().length} / ${max} characters`
</script>

<template>
  <BaseDialog
    :open="open"
    :title="isEdit ? (bug.localDraft ? 'Edit bug report' : `Edit ${bug.key}`) : 'Report a bug'"
    size="lg"
    :before-close="confirmClose"
    @close="emit('close')"
  >
    <form id="bug-form" novalidate @submit.prevent="handleSubmit">
      <p class="form-required-note">
        Fields marked <span aria-hidden="true">*</span> are required.
        <template v-if="!isEdit">The bug ID is assigned when you save, and you’re recorded as the reporter.</template>
      </p>

      <div v-if="offline" class="form-alert form-alert--info" role="status">
        <AppIcon name="wifi-off" :size="16" />
        <span>You’re offline: this is saved on this phone only, and isn’t sent to the server yet.</span>
      </div>

      <div v-if="notice" class="form-alert form-alert--info" role="status">
        <AppIcon name="alert" :size="16" />
        <span>{{ notice }}</span>
      </div>

      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <fieldset class="form-fieldset" :disabled="saving">
        <div class="form-grid form-grid--2">
          <FormField
            v-if="!isEdit"
            id="bug-project"
            label="Project"
            :error="errors.projectId"
            required
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <select
                id="bug-project"
                v-model="form.projectId"
                class="form-control"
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
            id="bug-title"
            label="Title"
            :hint="counter(form.title, TASK_TITLE_MAX)"
            :error="errors.title"
            required
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <input
                id="bug-title"
                v-model="form.title"
                class="form-control"
                type="text"
                autocomplete="off"
                autofocus
                placeholder="What is broken? e.g. “Export button does nothing on Invoices”"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                aria-required="true"
              />
            </template>
          </FormField>

          <FormField
            id="bug-severity"
            label="Severity"
            :hint="BUG_SEVERITIES.find((item) => item.key === form.severity)?.description ?? 'How bad is the impact?'"
            :error="errors.severity"
            required
          >
            <template #default="{ describedBy, invalid }">
              <select
                id="bug-severity"
                v-model="form.severity"
                class="form-control"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                aria-required="true"
              >
                <option value="" disabled>Choose a severity</option>
                <option v-for="severity in BUG_SEVERITIES" :key="severity.key" :value="severity.key">
                  {{ severity.label }}
                </option>
              </select>
            </template>
          </FormField>

          <FormField id="bug-priority" label="Priority" hint="How soon should it be fixed?" :error="errors.priority" required>
            <template #default="{ describedBy, invalid }">
              <select
                id="bug-priority"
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
            id="bug-steps"
            label="Steps to reproduce"
            :hint="counter(form.stepsToReproduce, BUG_STEPS_MAX)"
            :error="errors.stepsToReproduce"
            :required="!isEdit || Boolean(bug?.stepsToReproduce)"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <textarea
                id="bug-steps"
                v-model="form.stepsToReproduce"
                class="form-control"
                rows="4"
                placeholder="1. Open Billing › Invoices&#10;2. Click Export"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField
            id="bug-expected"
            label="Expected result"
            :hint="counter(form.expectedResult, BUG_RESULT_MAX)"
            :error="errors.expectedResult"
            :required="!isEdit || Boolean(bug?.expectedResult)"
          >
            <template #default="{ describedBy, invalid }">
              <textarea
                id="bug-expected"
                v-model="form.expectedResult"
                class="form-control"
                rows="3"
                placeholder="What should happen"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField
            id="bug-actual"
            label="Actual result"
            :hint="counter(form.actualResult, BUG_RESULT_MAX)"
            :error="errors.actualResult"
            :required="!isEdit || Boolean(bug?.actualResult)"
          >
            <template #default="{ describedBy, invalid }">
              <textarea
                id="bug-actual"
                v-model="form.actualResult"
                class="form-control"
                rows="3"
                placeholder="What happens instead"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField id="bug-environment" label="Environment" :error="errors.environment">
            <template #default="{ describedBy, invalid }">
              <select
                id="bug-environment"
                v-model="form.environment"
                class="form-control"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              >
                <option value="">Not specified</option>
                <option v-for="environment in BUG_ENVIRONMENTS" :key="environment.key" :value="environment.key">
                  {{ environment.label }}
                </option>
              </select>
            </template>
          </FormField>

          <FormField id="bug-browser" label="Browser / device" :error="errors.browserDevice">
            <template #default="{ describedBy, invalid }">
              <input
                id="bug-browser"
                v-model="form.browserDevice"
                class="form-control"
                type="text"
                :maxlength="BUG_BROWSER_MAX + 20"
                placeholder="e.g. Safari 18 on iPhone 15"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField id="bug-reporter" label="Reporter">
            <template #default>
              <input
                id="bug-reporter"
                class="form-control"
                type="text"
                readonly
                :value="isEdit ? (usersById[bug.reporterId]?.name ?? 'Unknown') : 'You'"
              />
            </template>
          </FormField>

          <FormField
            id="bug-assignee"
            label="Assignee"
            :hint="assigneeHint"
            :error="errors.assigneeId"
          >
            <template #default="{ describedBy, invalid }">
              <select
                id="bug-assignee"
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

          <FormField
            id="bug-related"
            label="Related task"
            :hint="relatedHint"
            :error="errors.relatedTaskId"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <select
                id="bug-related"
                v-model="form.relatedTaskId"
                class="form-control"
                :disabled="!form.projectId || relatedLocked"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              >
                <option value="">None</option>
                <option v-for="option in relatedTaskOptions" :key="option.value" :value="option.value">
                  {{ option.label }}
                </option>
              </select>
            </template>
          </FormField>

          <FormField
            id="bug-description"
            label="Description"
            :hint="`Anything else that helps: frequency, logs, who is affected. ${form.description.trim().length} / 2000`"
            :error="errors.description"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <textarea
                id="bug-description"
                v-model="form.description"
                class="form-control"
                rows="3"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField
            v-if="!isEdit"
            id="bug-files"
            label="Attachments"
            :hint="`Screenshots, recordings, PDFs or logs. Up to ${EVIDENCE_MAX_ITEMS} files of 10 MB each.`"
            :error="errors.files"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <div class="bug-files">
                <input
                  id="bug-files"
                  ref="fileInput"
                  class="visually-hidden"
                  type="file"
                  multiple
                  :accept="EVIDENCE_ACCEPT"
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                  @change="addFiles"
                />
                <p v-if="offline && !files.length" class="bug-files__offline">
                  <AppIcon name="wifi-off" :size="14" />
                  {{ BUG_MESSAGES.attachmentsOffline }}
                </p>
                <button v-if="!offline" type="button" class="btn btn--secondary btn--sm" @click="fileInput?.click()">
                  <AppIcon name="paperclip" :size="14" />
                  Add files
                </button>
                <ul v-if="files.length" role="list" class="bug-files__list">
                  <li v-for="(file, index) in files" :key="`${file.name}-${index}`" class="bug-files__item">
                    <AppIcon name="file" :size="14" />
                    <span class="bug-files__name">{{ file.name }}</span>
                    <span class="bug-files__size">{{ formatFileSize(file.size) }}</span>
                    <button
                      type="button"
                      class="icon-btn"
                      :aria-label="`Remove ${file.name}`"
                      @click="removeFile(index)"
                    >
                      <AppIcon name="close" :size="14" />
                    </button>
                  </li>
                </ul>
              </div>
            </template>
          </FormField>
        </div>
      </fieldset>
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="cancel">Cancel</button>
      <button type="submit" form="bug-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Saving…' : offline ? 'Save on this phone' : isEdit ? 'Save changes' : 'Report bug' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.bug-files {
  display: grid;
  gap: var(--space-2);
  justify-items: start;
}

.bug-files__list {
  display: grid;
  gap: var(--space-1);
  width: 100%;
}

.bug-files__item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
  padding: var(--space-1) var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  font-size: var(--text-sm);
}

.bug-files__name {
  overflow: hidden;
  flex: 1;
  min-width: 0;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.bug-files__size {
  color: var(--color-text-muted);
  white-space: nowrap;
}

.bug-files__offline {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}
</style>
