<script setup>
/*
 * Record a decision in the project's Decision Log, or edit one. What was decided, why, when, who decided,
 * the meeting it was decided in (optional), the tasks and bugs it concerns, and (recording only) the
 * active decision it replaces. A decision from the minutes keeps their text and date (they're changed
 * with a revision of the minutes); its rationale, deciders and links can be changed here.
 * Plain text only. The API checks everything again.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import FormField from '@/components/base/FormField.vue'
import MemberChecklist from '@/components/base/MemberChecklist.vue'
import TaskPickerDialog from '@/components/meetings/minutes/TaskPickerDialog.vue'
import TaskTypeIcon from '@/components/tasks/TaskTypeIcon.vue'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import { fetchProjectMeetings } from '@/services/meetingService.js'
import {
  DECISION_LIMITS,
  decisionForm,
  decisionOptionLabel,
  replacementOptions,
  toDecisionPayload,
  todayIso,
  validateDecision,
} from '@/utils/decisions.js'

const DAY_MS = 24 * 60 * 60 * 1000
/** How far back the "Decided in" list looks (the API lists at most 62 days at a time). */
const MEETING_DAYS_BACK = 60

const props = defineProps({
  open: { type: Boolean, default: false },
  project: { type: Object, required: true },
  /** The decision to edit; null to record a new one. */
  decision: { type: Object, default: null },
  /** The project's decisions (for "Replaces"). */
  decisions: { type: Array, default: () => [] },
  members: { type: Array, default: () => [] },
  currentUserId: { type: String, default: null },
  /** Called with the request body; throws on failure (the form shows the error). */
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const form = reactive(decisionForm())
const linked = ref([])
const errors = ref({})
const saveError = ref('')
const saving = ref(false)
const submitted = ref(false)
const pickerOpen = ref(false)
const initialSnapshot = ref('')
const meetings = ref([])

const isEdit = computed(() => Boolean(props.decision))
const fromMinutes = computed(() => props.decision?.source === 'minutes')
const today = computed(() => todayIso())
const replaceable = computed(() => replacementOptions(props.decisions))
const snapshot = () => JSON.stringify({ ...form, linked: linked.value.map((task) => task.id) })
const isDirty = computed(() => snapshot() !== initialSnapshot.value)

/** The project's meetings of the last two months (and the decision's own, if older). */
const meetingChoices = computed(() => {
  const list = meetings.value.map((meeting) => ({ id: meeting.id, title: meeting.title }))
  if (props.decision?.meetingId && !list.some((meeting) => meeting.id === props.decision.meetingId)) {
    list.unshift({ id: props.decision.meetingId, title: props.decision.meetingTitle || 'A meeting' })
  }
  return list
})

async function loadMeetings() {
  if (fromMinutes.value) return
  try {
    const now = Date.now()
    meetings.value = await fetchProjectMeetings(props.project.id, {
      from: now - MEETING_DAYS_BACK * DAY_MS,
      to: now + DAY_MS,
    })
  } catch {
    meetings.value = [] // the field is optional: the form works without it
  }
}

watch(
  () => props.open,
  async (open) => {
    if (!open) return
    Object.assign(form, decisionForm(props.decision, today.value))
    linked.value = (props.decision?.tasks ?? []).map((task) => ({ ...task }))
    errors.value = {}
    saveError.value = ''
    submitted.value = false
    initialSnapshot.value = snapshot()
    loadMeetings()
    await nextTick()
    document.getElementById(fromMinutes.value ? 'decision-rationale' : 'decision-title')?.focus()
  },
  { immediate: true },
)

watch(
  () => [form.title, form.rationale, form.decidedOn, linked.value.length],
  () => {
    if (submitted.value) errors.value = validate()
  },
)

function validate() {
  form.taskIds = linked.value.map((task) => task.id)
  return validateDecision(form, { today: today.value, fromMinutes: fromMinutes.value })
}

function addTask(task) {
  if (!linked.value.some((item) => item.id === task.id)) {
    linked.value = [...linked.value, { id: task.id, key: task.key, title: task.title, type: task.type }]
  }
}

function removeTask(task) {
  linked.value = linked.value.filter((item) => item.id !== task.id)
}

const FIELD_IDS = {
  title: 'decision-title',
  rationale: 'decision-rationale',
  decidedOn: 'decision-date',
  deciderIds: 'decision-decider-first',
  meetingId: 'decision-meeting',
  supersedesId: 'decision-supersedes',
  taskIds: 'decision-link-task',
}

async function focusFirstError() {
  await nextTick()
  const id = Object.keys(FIELD_IDS).find((field) => errors.value[field])
  if (id) document.getElementById(FIELD_IDS[id])?.focus()
}

async function handleSubmit() {
  submitted.value = true
  errors.value = validate()
  if (Object.keys(errors.value).length) {
    focusFirstError()
    return
  }
  saving.value = true
  saveError.value = ''
  try {
    await props.submit(toDecisionPayload(form, { fromMinutes: fromMinutes.value, isNew: !isEdit.value }))
    initialSnapshot.value = snapshot()
    emit('close')
  } catch (err) {
    errors.value = err?.errors ?? {}
    saveError.value = err?.message || 'Something went wrong. Please try again.'
    focusFirstError()
  } finally {
    saving.value = false
  }
}

const confirmDiscard = useDiscardConfirm()

async function confirmClose() {
  if (saving.value) return false
  return !isDirty.value || (await confirmDiscard(isEdit.value ? 'Discard your changes?' : 'Discard this decision?'))
}

async function cancel() {
  if (await confirmClose()) emit('close')
}
</script>

<template>
  <BaseDialog
    :open="open"
    :title="isEdit ? `Edit decision #${decision.number}` : 'Record a decision'"
    :before-close="confirmClose"
    @close="emit('close')"
  >
    <form id="decision-form" novalidate @submit.prevent="handleSubmit">
      <p class="decision-form__intro">
        A decision of {{ project.name }}, kept in its Decision Log for everyone who sees Meetings.
      </p>
      <p class="form-required-note">Fields marked <span aria-hidden="true">*</span> are required.</p>

      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <template v-if="fromMinutes">
        <div class="decision-form__minutes">
          <p class="decision-form__minutes-title">{{ decision.title }}</p>
          <p class="decision-form__note">
            From the minutes of {{ decision.meetingTitle || 'a meeting' }}. Its text and date are the minutes’ own:
            change them with a revision of the minutes.
          </p>
        </div>
      </template>
      <template v-else>
        <FormField id="decision-title" label="What was decided" :error="errors.title" required>
          <template #default="{ describedBy, invalid }">
            <textarea
              id="decision-title"
              v-model="form.title"
              class="form-control"
              rows="2"
              :maxlength="DECISION_LIMITS.title"
              placeholder="e.g. Use Stripe for card payments"
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
            />
          </template>
        </FormField>
      </template>

      <FormField
        id="decision-rationale"
        label="Why (rationale and context)"
        hint="The reasons, options considered and constraints, so the team remembers later."
        :error="errors.rationale"
      >
        <template #default="{ describedBy, invalid }">
          <textarea
            id="decision-rationale"
            v-model="form.rationale"
            class="form-control"
            rows="4"
            :maxlength="DECISION_LIMITS.rationale"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          />
        </template>
      </FormField>

      <div v-if="!fromMinutes" class="decision-form__row">
        <FormField id="decision-date" label="Decided on" :error="errors.decidedOn" required>
          <template #default="{ describedBy, invalid }">
            <input
              id="decision-date"
              v-model="form.decidedOn"
              type="date"
              class="form-control"
              min="2000-01-01"
              :max="today"
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
            />
          </template>
        </FormField>
        <FormField id="decision-meeting" label="Decided in (optional)" :error="errors.meetingId">
          <template #default="{ describedBy, invalid }">
            <select
              id="decision-meeting"
              v-model="form.meetingId"
              class="form-control"
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
            >
              <option value="">No meeting</option>
              <option v-for="meeting in meetingChoices" :key="meeting.id" :value="meeting.id">{{ meeting.title }}</option>
            </select>
          </template>
        </FormField>
      </div>

      <fieldset class="decision-form__fieldset">
        <legend class="decision-form__label">Decided by</legend>
        <p v-if="errors.deciderIds" id="decision-deciders-error" class="decision-form__error" role="alert">
          {{ errors.deciderIds }}
        </p>
        <MemberChecklist
          v-model="form.deciderIds"
          :users="members"
          :current-user-id="currentUserId"
          first-id="decision-decider-first"
        />
      </fieldset>

      <FormField
        v-if="!isEdit && replaceable.length"
        id="decision-supersedes"
        label="Replaces (optional)"
        hint="The older decision is marked superseded by this one."
        :error="errors.supersedesId"
      >
        <template #default="{ describedBy, invalid }">
          <select
            id="decision-supersedes"
            v-model="form.supersedesId"
            class="form-control"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          >
            <option value="">Nothing</option>
            <option v-for="option in replaceable" :key="option.id" :value="option.id">
              {{ decisionOptionLabel(option) }}
            </option>
          </select>
        </template>
      </FormField>

      <div class="decision-form__tasks">
        <p class="decision-form__label">Related tasks and bugs</p>
        <p v-if="errors.taskIds" class="decision-form__error" role="alert">{{ errors.taskIds }}</p>
        <ul v-if="linked.length" class="decision-form__task-list">
          <li v-for="task in linked" :key="task.id" class="decision-form__task">
            <TaskTypeIcon :type="task.type" :size="16" />
            <span class="decision-form__task-key">{{ task.key }}</span>
            <span class="decision-form__task-title">{{ task.title }}</span>
            <button type="button" class="btn btn--ghost btn--sm" :aria-label="`Remove ${task.key}`" @click="removeTask(task)">
              <AppIcon name="close" :size="14" />
            </button>
          </li>
        </ul>
        <p v-if="decision?.hiddenTaskCount" class="decision-form__note">
          Also linked: {{ decision.hiddenTaskCount }} {{ decision.hiddenTaskCount === 1 ? 'bug' : 'bugs' }} you can’t see.
          They stay linked.
        </p>
        <button
          id="decision-link-task"
          type="button"
          class="btn btn--secondary btn--sm"
          :disabled="linked.length >= DECISION_LIMITS.tasks"
          @click="pickerOpen = true"
        >
          <AppIcon name="plus" :size="16" />
          Link a task or bug
        </button>
      </div>
    </form>

    <TaskPickerDialog
      :open="pickerOpen"
      :project="project"
      :linked-ids="linked.map((task) => task.id)"
      @pick="addTask"
      @close="pickerOpen = false"
    />

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="cancel">Cancel</button>
      <button type="submit" form="decision-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Saving…' : isEdit ? 'Save changes' : 'Record decision' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
#decision-form {
  display: grid;
  gap: var(--space-3);
}

.decision-form__intro {
  color: var(--color-text-secondary);
}

.decision-form__row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 200px), 1fr));
  gap: var(--space-3);
}

.decision-form__minutes {
  display: grid;
  gap: var(--space-1);
  padding: var(--space-3);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.decision-form__minutes-title {
  font-weight: var(--weight-semibold);
  overflow-wrap: anywhere;
  white-space: pre-line;
}

.decision-form__note {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.decision-form__label {
  padding: 0;
  color: var(--color-gray-800);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.decision-form__error {
  color: var(--tone-red-fg);
  font-size: var(--text-sm);
}

.decision-form__fieldset {
  display: grid;
  gap: var(--space-1);
  margin: 0;
  padding: 0;
  border: 0;
}

.decision-form__tasks {
  display: grid;
  justify-items: start;
  gap: var(--space-2);
}

.decision-form__task-list {
  display: grid;
  gap: var(--space-1);
  width: 100%;
  margin: 0;
  padding: 0;
  list-style: none;
}

.decision-form__task {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 4px var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.decision-form__task-key {
  flex-shrink: 0;
  color: var(--color-text-secondary);
  font-weight: var(--weight-semibold);
}

.decision-form__task-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
