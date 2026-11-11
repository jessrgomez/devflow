<script setup>
/*
 * Record the result of running a test case:
 *   - passed / failed / blocked, with notes (required unless passed)
 *   - evidence: files (screenshots, recordings, logs) and links
 *   - failed: hand off to developers by creating a bug task or linking an existing one
 *   - retest (the last result failed): close the bug on a pass, or reopen it on a new failure
 * `submit` is an async function from the parent that saves and throws on failure.
 *
 * Android app, offline (Step 7): the parent saves on the phone (useLocalQa). Files wait for a
 * connection (links don't), a new bug is saved unassigned as a bug report on the phone, and a bug
 * isn't sent back or verified from here (the server checks who worked on the fix).
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import FormField from '@/components/base/FormField.vue'
import TestResultBadge from './TestResultBadge.vue'
import { FIX_READY_STATUSES, TEST_RESULT_STATUSES } from '@/constants/qaMeta.js'
import { QA_MESSAGES } from '@/offline/qaChanges.js'
import { useAuthStore } from '@/stores/authStore.js'
import { TASK_PRIORITIES, getStatusMeta } from '@/constants/taskMeta.js'
import { formatRelativeTime } from '@/utils/dates.js'
import { describeLink, formatFileSize } from '@/utils/evidence.js'
import { TASK_TITLE_MAX } from '@/utils/taskValidation.js'
import {
  EVIDENCE_ACCEPT,
  EVIDENCE_MAX_FILE_MB,
  EVIDENCE_MAX_ITEMS,
  RESULT_NOTES_MAX,
  checkEvidenceFile,
  parseEvidenceLink,
  toTestResultPayload,
  validateTestResultForm,
} from '@/utils/testResultValidation.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  /** A row from buildTestCaseRows(): the case, its newest result and that result's bug. */
  row: { type: Object, default: null },
  /** Project members, for the new bug's assignee. */
  members: { type: Array, default: () => [] },
  /** All tasks in the project; bugs can be linked. */
  tasks: { type: Array, default: () => [] },
  /** bugs.create in this project: a failure can be handed off as a new bug. */
  canReportBugs: { type: Boolean, default: true },
  /** bugs.view in this project: a failure can be linked to an existing bug. */
  seesBugs: { type: Boolean, default: true },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const auth = useAuthStore()
const offline = computed(() => auth.isOffline)

// Used to focus the first field with an error after a failed submit (in form order).
const FIELD_ELEMENT_IDS = {
  status: 'result-status-passed',
  notes: 'result-notes',
  bugTitle: 'result-bug-title',
  bugPriority: 'result-bug-priority',
  bugAssigneeId: 'result-bug-assignee',
  bugTaskId: 'result-bug-task',
}

const HANDOFF_OPTIONS = [
  { key: 'create', label: 'Create a bug task', hint: 'Steps, actual result and evidence links are copied into it.' },
  { key: 'link', label: 'Link an existing bug', hint: '' },
  { key: 'none', label: 'Don’t hand off now', hint: 'You can create the bug when you run this test again.' },
]
const OFFLINE_CREATE = {
  key: 'create',
  label: 'Create a bug report',
  hint: 'Saved on this phone in Issues & Bugs, unassigned, with the steps and actual result. It will be sent with this result.',
}
// Only the hand-offs the role permissions allow here (the API refuses the others).
const handoffOptions = computed(() =>
  HANDOFF_OPTIONS.filter(
    (option) => (option.key !== 'create' || props.canReportBugs) && (option.key !== 'link' || props.seesBugs),
  ).map((option) => (offline.value && option.key === 'create' ? OFFLINE_CREATE : option)),
)
const defaultHandoff = () => (previousBug.value && props.seesBugs ? 'link' : props.canReportBugs ? 'create' : 'none')

const form = reactive({
  status: '',
  notes: '',
  handoff: 'create',
  bugTitle: '',
  bugPriority: 'medium',
  bugAssigneeId: '',
  bugTaskId: '',
  reopenBug: true,
  closeBug: false,
})
const evidence = ref([])
const linkText = ref('')
const evidenceError = ref('')
const errors = ref({})
const submitted = ref(false)
const saving = ref(false)
const saveError = ref('')
/** Offline: the person was told a bug step they ticked is left out (see handleSubmit). */
const confirmedWithoutStep = ref(false)
const initialSnapshot = ref('')
const fileInputRef = ref(null)
const linkInputRef = ref(null)
const attachButtonRef = ref(null)

// ---------- Retest context ----------
const previousResult = computed(() => props.row?.latestResult ?? null)
const isRetest = computed(() => previousResult.value?.status === 'failed')
/** The bug the last failure was handed off as, if any. */
const previousBug = computed(() => (isRetest.value ? props.row?.bugTask : null) ?? null)

const bugOptions = computed(() => {
  const bugs = props.tasks.filter((task) => task.type === 'bug' || task.id === previousBug.value?.id)
  const isOpen = (task) => task.status !== 'done'
  return bugs
    .sort((a, b) => Number(isOpen(b)) - Number(isOpen(a)) || a.key.localeCompare(b.key, undefined, { numeric: true }))
    .map((task) => ({ value: task.id, label: `${task.key} · ${task.title} (${getStatusMeta(task.status).label})` }))
})
const linkedBug = computed(() => props.tasks.find((task) => task.id === form.bugTaskId) ?? null)
const linkedBugFixReady = computed(
  () => form.handoff === 'link' && Boolean(linkedBug.value) && FIX_READY_STATUSES.includes(linkedBug.value.status),
)
const canReopenLinkedBug = computed(() => linkedBugFixReady.value && !offline.value)
// Only a fix that was sent to QA can be verified (the bug is In QA on the board).
const fixToVerify = computed(
  () => form.status === 'passed' && Boolean(previousBug.value) && previousBug.value.status === 'qa',
)
const canCloseBug = computed(() => fixToVerify.value && !offline.value)

const notesField = computed(() => {
  if (form.status === 'failed') {
    return { label: 'Actual result', required: true, placeholder: 'What happened instead of the expected result? Include the browser or device.' }
  }
  if (form.status === 'blocked') {
    return { label: 'What’s blocking it?', required: true, placeholder: 'e.g. Staging doesn’t have the new build yet' }
  }
  return { label: 'Notes', required: false, placeholder: 'Anything worth knowing, e.g. the browsers you tested' }
})

// ---------- Form lifecycle ----------
const isDirty = computed(
  () => JSON.stringify(form) !== initialSnapshot.value || evidence.value.length > 0 || Boolean(linkText.value.trim()),
)

function resetForm() {
  const row = props.row
  if (!row) return
  Object.assign(form, {
    status: '',
    notes: '',
    handoff: defaultHandoff(),
    bugTitle: `${row.key} fails: ${row.title}`.slice(0, TASK_TITLE_MAX),
    bugPriority: row.priority,
    bugAssigneeId: '',
    bugTaskId: previousBug.value?.id ?? '',
    reopenBug: true,
    // A bug that's In QA is waiting for exactly this retest.
    closeBug: previousBug.value?.status === 'qa',
  })
  evidence.value = []
  linkText.value = ''
  evidenceError.value = ''
  errors.value = {}
  submitted.value = false
  saveError.value = ''
  confirmedWithoutStep.value = false
  initialSnapshot.value = JSON.stringify(form)
}

watch(
  () => props.open,
  (open) => {
    if (open) resetForm()
  },
  { immediate: true },
)

function validate() {
  return validateTestResultForm(form, {
    memberIds: props.members.map((user) => user.id),
    bugTaskIds: bugOptions.value.map((option) => option.value),
  })
}

watch(
  form,
  () => {
    if (submitted.value) errors.value = validate()
  },
  { deep: true },
)

// ---------- Evidence ----------
let evidenceUid = 0
const evidenceIsFull = computed(() => evidence.value.length >= EVIDENCE_MAX_ITEMS)

function handleFilesChosen(event) {
  const files = [...event.target.files]
  event.target.value = '' // lets the same file be chosen again after removing it
  const problems = []

  for (const file of files) {
    if (evidence.value.length >= EVIDENCE_MAX_ITEMS) {
      problems.push(`Only ${EVIDENCE_MAX_ITEMS} items can be attached, so some files were left out.`)
      break
    }
    const problem = checkEvidenceFile(file)
    if (problem) problems.push(problem)
    else evidence.value.push({ uid: ++evidenceUid, type: 'file', file, name: file.name, size: file.size })
  }
  evidenceError.value = problems.join(' ')
}

/** Returns false (and shows why) if the pasted text isn't a link that can be added. */
function addLink() {
  if (evidenceIsFull.value) {
    evidenceError.value = `Only ${EVIDENCE_MAX_ITEMS} items can be attached.`
    return false
  }
  const { url, error } = parseEvidenceLink(linkText.value)
  if (error) {
    evidenceError.value = error
    return false
  }
  evidence.value.push({ uid: ++evidenceUid, type: 'link', url, name: describeLink(url) })
  linkText.value = ''
  evidenceError.value = ''
  return true
}

function removeEvidence(uid) {
  evidence.value = evidence.value.filter((item) => item.uid !== uid)
  evidenceError.value = ''
  ;(attachButtonRef.value ?? linkInputRef.value)?.focus() // offline there's no Attach button
}

// ---------- Submit ----------
async function handleSubmit() {
  if (saving.value) return // a second submit while the first is saving would record it twice
  submitted.value = true
  errors.value = validate()

  const firstInvalidField = Object.keys(FIELD_ELEMENT_IDS).find((field) => errors.value[field])
  if (firstInvalidField) {
    await nextTick()
    document.getElementById(FIELD_ELEMENT_IDS[firstInvalidField])?.focus()
    return
  }
  // A link pasted but not added yet is added now, so it isn't silently dropped.
  if (linkText.value.trim() && !addLink()) {
    linkInputRef.value?.focus()
    return
  }
  // Offline, files chosen before the connection went stay in the form, with what to do.
  if (offline.value && evidence.value.some((item) => item.type === 'file')) {
    evidenceError.value = `${QA_MESSAGES.filesOffline} Or remove the files to save the result on this phone.`
    saveError.value = evidenceError.value // at the top too: the evidence may be out of view
    linkInputRef.value?.focus()
    return
  }
  // Offline, a bug to send back or verify (ticked before the connection went) is left out: once,
  // the person is told so, and saving again saves without it.
  const droppedStep = offline.value && ((linkedBugFixReady.value && form.reopenBug) || (fixToVerify.value && form.closeBug))
  if (droppedStep && !confirmedWithoutStep.value) {
    confirmedWithoutStep.value = true
    saveError.value = `${QA_MESSAGES.bugStepsOffline} Save again to save the result without it; do it from here once you’re back online.`
    return
  }

  // Offline: no assignee, and no bug sent back or verified (those need the server). Online, a bug
  // is sent back only when that was offered (it's fix-ready) and ticked.
  const values = offline.value
    ? { ...form, bugAssigneeId: '', reopenBug: false, closeBug: false }
    : { ...form, reopenBug: canReopenLinkedBug.value && form.reopenBug }
  saving.value = true
  saveError.value = ''
  try {
    await props.submit(toTestResultPayload(values, evidence.value))
    initialSnapshot.value = JSON.stringify(form)
    evidence.value = []
    emit('close')
  } catch (err) {
    errors.value = { ...errors.value, ...(err?.errors ?? {}) }
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

const confirmDiscard = useDiscardConfirm()

async function confirmClose() {
  if (saving.value) return false
  return !isDirty.value || (await confirmDiscard('Discard this result? It hasn’t been saved.'))
}

async function cancel() {
  if (await confirmClose()) emit('close')
}
</script>

<template>
  <BaseDialog
    :open="open"
    :title="row ? (isRetest ? `Retest ${row.key}` : `Record result for ${row.key}`) : 'Record result'"
    size="lg"
    :before-close="confirmClose"
    @close="emit('close')"
  >
    <form v-if="row" id="test-result-form" novalidate @submit.prevent="handleSubmit">
      <div class="context">
        <p class="context__title">{{ row.title }}</p>
        <p v-if="previousResult" class="context__last">
          Last result: <TestResultBadge :status="previousResult.status" />
          <span>{{ formatRelativeTime(previousResult.executedAt) }}</span>
        </p>
        <p v-if="previousBug" class="context__bug">
          <AppIcon name="bug" :size="14" />
          Handed off as <strong class="task-key">{{ previousBug.key }}</strong>, now
          {{ getStatusMeta(previousBug.status).label }}.
        </p>
        <details class="context__steps">
          <summary>Show the {{ row.steps.length }} {{ row.steps.length === 1 ? 'step' : 'steps' }}</summary>
          <p v-if="row.preconditions" class="context__preconditions">
            <strong>Preconditions:</strong> {{ row.preconditions }}
          </p>
          <ol>
            <li v-for="(step, index) in row.steps" :key="index">
              {{ step.action }}
              <span class="context__expected">Expected: {{ step.expected }}</span>
            </li>
          </ol>
        </details>
      </div>

      <div v-if="offline" class="form-alert form-alert--info" role="status">
        <AppIcon name="wifi-off" :size="16" />
        <span>You’re offline: this result is saved on this phone only, and isn’t sent to the server yet.</span>
      </div>

      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <fieldset class="form-fieldset" :disabled="saving">
        <!-- Result -->
        <fieldset class="form-fieldset" :aria-describedby="errors.status ? 'result-status-error' : undefined">
          <legend class="field-legend">Result <span class="field-legend__required" aria-hidden="true">*</span></legend>
          <div class="result-options">
            <label
              v-for="option in TEST_RESULT_STATUSES"
              :key="option.key"
              class="result-option"
              :class="[`result-option--${option.key}`, { 'is-selected': form.status === option.key }]"
            >
              <input
                :id="`result-status-${option.key}`"
                v-model="form.status"
                type="radio"
                name="result-status"
                :value="option.key"
                :aria-invalid="errors.status ? 'true' : undefined"
              />
              <AppIcon :name="option.icon" :size="18" class="result-option__icon" />
              {{ option.label }}
            </label>
          </div>
          <p v-if="errors.status" id="result-status-error" class="field-error-text">
            <AppIcon name="alert" :size="14" />
            {{ errors.status }}
          </p>
        </fieldset>

        <!-- Notes -->
        <FormField
          id="result-notes"
          :label="notesField.label"
          :hint="`${form.notes.length} / ${RESULT_NOTES_MAX} characters`"
          :error="errors.notes"
          :required="notesField.required"
          class="section"
        >
          <template #default="{ describedBy, invalid }">
            <textarea
              id="result-notes"
              v-model="form.notes"
              class="form-control"
              rows="4"
              :placeholder="notesField.placeholder"
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
              :aria-required="notesField.required ? 'true' : undefined"
            />
          </template>
        </FormField>

        <!-- Evidence -->
        <fieldset class="form-fieldset section" aria-describedby="result-evidence-help">
          <legend class="field-legend">Evidence</legend>
          <p id="result-evidence-help" class="help-text">
            Screenshots, recordings, PDFs or logs up to {{ EVIDENCE_MAX_FILE_MB }} MB each, or links (CI run, video).
            Up to {{ EVIDENCE_MAX_ITEMS }} items, saved with the result for the whole team.
          </p>

          <p v-if="offline" class="help-text">{{ QA_MESSAGES.filesOffline }}</p>
          <div class="evidence-actions">
            <button
              v-if="!offline"
              ref="attachButtonRef"
              type="button"
              class="btn btn--secondary btn--sm"
              :disabled="evidenceIsFull"
              @click="fileInputRef.click()"
            >
              <AppIcon name="paperclip" :size="14" />
              Attach files
            </button>
            <input
              ref="fileInputRef"
              type="file"
              multiple
              :accept="EVIDENCE_ACCEPT"
              hidden
              @change="handleFilesChosen"
            />
            <div class="evidence-link">
              <label for="result-evidence-link" class="visually-hidden">Link to evidence</label>
              <input
                id="result-evidence-link"
                ref="linkInputRef"
                v-model="linkText"
                type="url"
                class="form-control"
                placeholder="https://"
                autocomplete="off"
                :disabled="evidenceIsFull"
                :aria-invalid="evidenceError && linkText ? 'true' : undefined"
                aria-describedby="result-evidence-error"
                @keydown.enter.prevent="addLink"
              />
              <button type="button" class="btn btn--secondary btn--sm" :disabled="evidenceIsFull" @click="addLink">
                <AppIcon name="link" :size="14" />
                Add link
              </button>
            </div>
          </div>

          <div id="result-evidence-error" aria-live="polite">
            <p v-if="evidenceError" class="field-error-text">
              <AppIcon name="alert" :size="14" />
              {{ evidenceError }}
            </p>
          </div>

          <ul v-if="evidence.length" role="list" class="pending-evidence" aria-label="Evidence to save">
            <li v-for="item in evidence" :key="item.uid" class="pending-evidence__item">
              <AppIcon :name="item.type === 'link' ? 'link' : 'file'" :size="16" class="pending-evidence__icon" />
              <span class="pending-evidence__name">{{ item.name }}</span>
              <span v-if="item.size != null" class="pending-evidence__size">{{ formatFileSize(item.size) }}</span>
              <button
                type="button"
                class="icon-btn pending-evidence__remove"
                :aria-label="`Remove ${item.name}`"
                @click="removeEvidence(item.uid)"
              >
                <AppIcon name="close" :size="16" />
              </button>
            </li>
          </ul>
        </fieldset>

        <!-- Failed: hand off to developers -->
        <fieldset v-if="form.status === 'failed'" class="form-fieldset section handoff-fieldset">
          <legend class="field-legend">Hand off to developers</legend>
          <div class="choice-list">
            <label v-for="option in handoffOptions" :key="option.key" class="choice">
              <input v-model="form.handoff" type="radio" name="result-handoff" :value="option.key" />
              <span>
                {{ option.label }}
                <span v-if="option.hint" class="choice__hint">{{ option.hint }}</span>
              </span>
            </label>
          </div>

          <div v-if="form.handoff === 'create'" class="form-grid form-grid--2 handoff__fields">
            <FormField
              id="result-bug-title"
              label="Bug title"
              :hint="`${form.bugTitle.trim().length} / ${TASK_TITLE_MAX} characters`"
              :error="errors.bugTitle"
              required
              class="form-grid__full"
            >
              <template #default="{ describedBy, invalid }">
                <input
                  id="result-bug-title"
                  v-model="form.bugTitle"
                  class="form-control"
                  type="text"
                  autocomplete="off"
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                  aria-required="true"
                />
              </template>
            </FormField>
            <FormField id="result-bug-priority" label="Priority" :error="errors.bugPriority" required>
              <template #default="{ describedBy, invalid }">
                <select
                  id="result-bug-priority"
                  v-model="form.bugPriority"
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
              id="result-bug-assignee"
              label="Assign to"
              :hint="offline ? QA_MESSAGES.assigneeOffline : ''"
              :error="errors.bugAssigneeId"
            >
              <template #default="{ describedBy, invalid }">
                <select
                  id="result-bug-assignee"
                  v-model="form.bugAssigneeId"
                  class="form-control"
                  :disabled="offline"
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                >
                  <option value="">Unassigned</option>
                  <option v-for="user in members" :key="user.id" :value="user.id">{{ user.name }}</option>
                </select>
              </template>
            </FormField>
          </div>

          <div v-else-if="form.handoff === 'link'" class="handoff__fields">
            <FormField id="result-bug-task" label="Bug" :error="errors.bugTaskId" required>
              <template #default="{ describedBy, invalid }">
                <select
                  id="result-bug-task"
                  v-model="form.bugTaskId"
                  class="form-control"
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                  aria-required="true"
                >
                  <option value="" disabled>Choose a bug</option>
                  <option v-for="option in bugOptions" :key="option.value" :value="option.value">
                    {{ option.label }}
                  </option>
                </select>
              </template>
            </FormField>
            <p v-if="linkedBugFixReady && offline" class="help-text">{{ QA_MESSAGES.bugStepsOffline }}</p>
            <label v-if="canReopenLinkedBug" class="choice choice--checkbox">
              <input v-model="form.reopenBug" type="checkbox" />
              <span>
                Send {{ linkedBug.key }} back:
                {{ linkedBug.status === 'qa' ? 'it fails QA and goes back to In progress' : 'reopen it (back to Open, to be triaged)' }}
              </span>
            </label>
          </div>
        </fieldset>

        <!-- Passed retest: close the bug -->
        <p v-if="fixToVerify && offline" class="help-text section">
          Verifying the fix for {{ previousBug.key }} waits until you’re back online. {{ QA_MESSAGES.bugStepsOffline }}
        </p>
        <label v-if="canCloseBug" class="choice choice--checkbox section close-bug">
          <input v-model="form.closeBug" type="checkbox" />
          <span>
            Verify the fix for {{ previousBug.key }}: move it to Verified
            <span class="choice__hint">
              This passing retest confirms the fix. Someone other than the bug’s assignee has to verify it.
            </span>
          </span>
        </label>
      </fieldset>
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="cancel">Cancel</button>
      <button type="submit" form="test-result-form" class="btn btn--primary" :disabled="saving || !row">
        {{ saving ? 'Saving…' : offline ? 'Save on this phone' : 'Save result' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.section {
  margin-top: var(--space-5);
}

.help-text {
  margin-bottom: var(--space-3);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

/* ---------- What is being tested ---------- */
.context {
  margin-bottom: var(--space-5);
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.context__title {
  color: var(--color-text);
  font-weight: var(--weight-semibold);
  overflow-wrap: anywhere;
}

.context__last,
.context__bug {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: var(--space-2);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.context__steps {
  margin-top: var(--space-2);
  font-size: var(--text-sm);
}

.context__steps summary {
  width: fit-content;
  color: var(--color-link);
  font-weight: var(--weight-semibold);
  cursor: pointer;
}

.context__steps ol {
  display: grid;
  gap: var(--space-2);
  margin: var(--space-2) 0 0;
  padding-left: var(--space-5);
  color: var(--color-gray-700);
}

.context__preconditions {
  margin-top: var(--space-2);
  color: var(--color-gray-700);
}

.context__expected {
  display: block;
  color: var(--color-text-muted);
}

/* ---------- Result choice ---------- */
.result-options {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-2);
}

.result-option {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 44px;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border-strong);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  font-weight: var(--weight-semibold);
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease;
}

.result-option:hover {
  background: var(--color-bg-hover);
}

.result-option:active {
  background: var(--color-gray-100);
}

.result-option__icon {
  color: var(--color-text-muted);
}

.result-option--passed.is-selected {
  border-color: var(--tone-teal-fg);
  background: var(--tone-teal-bg);
  color: var(--tone-teal-fg);
}

.result-option--failed.is-selected {
  border-color: var(--tone-red-fg);
  background: var(--tone-red-bg);
  color: var(--tone-red-fg);
}

.result-option--blocked.is-selected {
  border-color: var(--tone-amber-fg);
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}

.result-option.is-selected .result-option__icon {
  color: currentColor;
}

/* ---------- Evidence ---------- */
.evidence-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.evidence-link {
  display: flex;
  flex: 1 1 260px;
  gap: var(--space-2);
}

.evidence-link .form-control {
  min-height: 30px;
  padding-top: 4px;
  padding-bottom: 4px;
}

.pending-evidence {
  display: grid;
  gap: var(--space-1);
  margin: var(--space-3) 0 0;
}

.pending-evidence__item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 2px 2px 2px var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  font-size: var(--text-sm);
}

.pending-evidence__icon {
  color: var(--color-text-muted);
}

.pending-evidence__name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pending-evidence__size {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  white-space: nowrap;
}

.pending-evidence__remove {
  width: 32px;
  height: 32px;
}

/* ---------- Handoff and checkboxes ---------- */
.handoff-fieldset {
  padding: var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.handoff-fieldset .field-legend {
  float: left; /* keeps the legend inside the bordered box */
  width: 100%;
}

.choice-list {
  display: grid;
  clear: both;
  gap: var(--space-2);
}

.choice {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  color: var(--color-gray-800);
  cursor: pointer;
}

.choice input {
  flex-shrink: 0;
  margin-top: 3px;
}

.choice__hint {
  display: block;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.handoff__fields {
  margin-top: var(--space-4);
}

.choice--checkbox {
  margin-top: var(--space-3);
}

.close-bug {
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

@media (max-width: 479px) {
  .result-options {
    grid-template-columns: 1fr;
  }
}
</style>
