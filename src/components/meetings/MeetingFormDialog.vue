<script setup>
/*
 * Schedule or edit a meeting: title, date and time in a time zone (yours by default; repeats keep
 * that local time), length, repeat, who's invited, a description, the agenda (optional items with a
 * title, details and minutes, added, removed and moved up or down here) and an optional link of
 * its own (else the project's call link). Validation runs on submit, then live while fixing.
 * `submit` saves and throws on failure (the API's field errors are shown at their fields).
 *
 * Its kind (online, outside demo mode): a plain meeting, a Daily Standup, a Bug Review or a Sprint
 * Review (about one of the project's sprints). A new meeting starts with its kind's agenda (while the
 * agenda is empty or still that template); changing the kind of a saved meeting never touches its agenda.
 *
 * Meeting templates (online, outside demo mode): a new meeting can start from one of the project's
 * templates ("Start from": everything but the date). mode="template" edits a template instead: a name,
 * what it's for and an optional usual start time, no date and no sprint (utils/meetingTemplates.js).
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import FormField from '@/components/base/FormField.vue'
import MemberChecklist from '@/components/base/MemberChecklist.vue'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import { MEETING_TYPES } from '@/constants/meetingTypes.js'
import { IS_DEMO } from '@/demo/demoMode.js'
import { fetchProjectSprints } from '@/services/meetingWorkflowService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useConfirmStore } from '@/stores/confirmStore.js'
import { MEETING_URL_MAX, isSafeMeetingLink } from '@/utils/meetingLink.js'
import {
  AGENDA_ITEM_DESCRIPTION_MAX,
  AGENDA_ITEM_TITLE_MAX,
  AGENDA_ITEMS_MAX,
  DURATION_OPTIONS,
  MEETING_AGENDA_MAX,
  MEETING_TITLE_MAX,
  REPEAT_OPTIONS,
  agendaFormItems,
  agendaTotal,
  dateAndTimeIn,
  emptyAgendaItem,
  localTimeZone,
  moveAgendaItem,
  startInstant,
  timeZoneOptions,
  toMeetingPayload,
  validateMeetingForm,
} from '@/utils/meetingValidation.js'
import { formatDuration } from '@/utils/meetings.js'
import {
  TEMPLATE_NAME_MAX,
  TEMPLATE_PURPOSE_MAX,
  meetingFormFromTemplate,
  templateFormValues,
  toTemplatePayload,
  validateTemplateForm,
} from '@/utils/meetingTemplates.js'
import {
  agendaTemplate,
  defaultSprint,
  meetingTypeFields,
  meetingTypeOf,
  replacesAgenda,
  validateMeetingType,
} from '@/utils/meetingWorkflows.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  /** Set to edit; null to schedule a new one. */
  meeting: { type: Object, default: null },
  project: { type: Object, required: true },
  /** The project's members (users), who can be invited. */
  members: { type: Array, default: () => [] },
  currentUserId: { type: String, default: null },
  /** A new meeting's title to start with (a meeting about a ticket: "WEB-147: ..."). */
  suggestedTitle: { type: String, default: '' },
  submit: { type: Function, required: true },
  /** 'meeting', or 'template' to edit a meeting template. */
  mode: { type: String, default: 'meeting' },
  /** Template mode: the template to edit; null for a new one. */
  template: { type: Object, default: null },
  /** Template mode, a new one: the values to start with (templateFromMeeting: "Save as template"). */
  initialTemplate: { type: Object, default: null },
  /** A new meeting: the project's templates it can start from. */
  templates: { type: Array, default: () => [] },
  /** A new meeting: the id of the template to start from (Templates' "Schedule from it"). */
  startTemplateId: { type: String, default: '' },
})

const emit = defineEmits(['close'])

const FIELD_ELEMENT_IDS = {
  title: 'meeting-title',
  meetingType: 'meeting-type',
  sprintId: 'meeting-sprint',
  startsAt: 'meeting-date',
  timeZone: 'meeting-zone',
  durationMinutes: 'meeting-duration',
  repeat: 'meeting-repeat',
  attendeeIds: 'meeting-attendees-first',
  agenda: 'meeting-agenda',
  url: 'meeting-url',
  name: 'meeting-template-name',
  purpose: 'meeting-template-purpose',
  startTime: 'meeting-time',
}

const isTemplate = computed(() => props.mode === 'template')
const isEdit = computed(() => Boolean(isTemplate.value ? props.template : props.meeting))
const dialogTitle = computed(() => {
  if (isTemplate.value) return isEdit.value ? `Edit template ${props.template.name}` : 'New meeting template'
  return isEdit.value ? `Edit ${props.meeting.title}` : 'Schedule a meeting'
})
const form = reactive({
  name: '',
  purpose: '',
  title: '',
  agenda: '',
  date: '',
  time: '',
  timeZone: localTimeZone(),
  durationMinutes: 30,
  repeat: 'none',
  allMembers: true,
  attendeeIds: [],
  url: '',
  agendaItems: [],
  meetingType: 'general',
  sprintId: '',
})
const errors = ref({})
const submitted = ref(false)
const saving = ref(false)
const saveError = ref('')
const initialSnapshot = ref('')
const isDirty = computed(() => JSON.stringify(form) !== initialSnapshot.value)
const zones = ref([])
const durations = computed(() => [...new Set([...DURATION_OPTIONS, Number(form.durationMinutes)])].sort((a, b) => a - b))
const projectHasLink = computed(() => isSafeMeetingLink(props.project.meetingUrl))

// ---------- Kind and sprint (the server's; not in demo mode, nor offline) ----------
const auth = useAuthStore()
const showsType = computed(() => !IS_DEMO && !auth.isOffline)
/** The project's sprints for a Sprint Review: null until loaded; loadError when they couldn't be. */
const sprints = ref(null)
const sprintsError = ref('')
/** Only the answer to the latest request counts (the dialog may reopen for another project meanwhile). */
let sprintsRequest = 0
async function loadSprints() {
  const request = ++sprintsRequest
  sprints.value = null
  sprintsError.value = ''
  try {
    const list = await fetchProjectSprints(props.project.id)
    if (request === sprintsRequest) sprints.value = list
  } catch (err) {
    if (request === sprintsRequest) sprintsError.value = err?.message || 'Couldn’t load the sprints.'
  }
}
const confirm = useConfirmStore()
/** The template a new meeting was filled in from ('' for none; declared before the watcher below). */
const startFrom = ref('')
/** The kind the agenda was last set for (declared before the watcher below: it runs at once). */
let previousType = 'general'

// Agenda items get a local id so Vue keeps each input with its item when one is moved or removed.
// (Declared before the watcher below: it runs at once when the dialog is created already open.)
let agendaUid = 0
function withUid(item) {
  return { uid: ++agendaUid, ...item }
}
const agendaFieldId = (index, field) => `meeting-agenda-${index}-${field}`
const agendaTotals = computed(() => agendaTotal(form.agendaItems, form.durationMinutes))
/** Read out for screen readers after an item is moved or removed. */
const agendaAnnouncement = ref('')

/** The next half hour from now, in the local zone: a sensible default start. */
function nextHalfHour() {
  const date = new Date(Date.now() + 30 * 60 * 1000)
  date.setMinutes(date.getMinutes() < 30 ? 30 : 60, 0, 0)
  return date
}

watch(
  () => props.open,
  (open) => {
    if (!open) return
    if (isTemplate.value) {
      const values = templateFormValues(props.template ?? props.initialTemplate)
      Object.assign(form, { ...values, agendaItems: values.agendaItems.map(withUid) })
      startFrom.value = ''
      previousType = form.meetingType
      sprints.value = null
      sprintsRequest++
      agendaAnnouncement.value = ''
      zones.value = timeZoneOptions(form.timeZone)
      initialSnapshot.value = JSON.stringify(form)
      errors.value = {}
      submitted.value = false
      saveError.value = ''
      return
    }
    const meeting = props.meeting
    const zone = meeting?.timeZone ?? localTimeZone()
    const { date, time } = dateAndTimeIn(meeting?.startsAt ?? nextHalfHour(), zone)
    Object.assign(form, {
      name: '',
      purpose: '',
      title: meeting?.title ?? props.suggestedTitle,
      agenda: meeting?.agenda ?? '',
      date,
      time,
      timeZone: zone,
      durationMinutes: meeting?.durationMinutes ?? 30,
      repeat: meeting?.repeat ?? 'none',
      allMembers: meeting?.allMembers ?? true,
      attendeeIds: meeting ? [...meeting.attendeeIds] : props.currentUserId ? [props.currentUserId] : [],
      url: meeting?.url ?? '',
      agendaItems: agendaFormItems(meeting?.agendaItems).map(withUid),
      meetingType: meetingTypeOf(meeting),
      sprintId: meeting?.sprintId ?? '',
    })
    previousType = form.meetingType
    sprints.value = null
    sprintsRequest++
    if (showsType.value) loadSprints()
    agendaAnnouncement.value = ''
    startFrom.value = ''
    const chosen = !meeting && props.startTemplateId && props.templates.find((item) => item.id === props.startTemplateId)
    if (chosen) applyTemplate(chosen)
    zones.value = timeZoneOptions(form.timeZone)
    initialSnapshot.value = JSON.stringify(form)
    errors.value = {}
    submitted.value = false
    saveError.value = ''
  },
  { immediate: true },
)

// A new meeting takes its kind's agenda, only while nothing of its own was typed (replacesAgenda);
// a Sprint Review suggests the running sprint. A saved meeting's agenda is never changed here.
watch(
  () => form.meetingType,
  (type) => {
    if (type === previousType) return // set together with its agenda (a template, or the dialog opening)
    if (!isEdit.value && replacesAgenda(form.agendaItems, previousType)) {
      form.agendaItems = agendaTemplate(type).map(withUid)
    }
    if (!isEdit.value && type === 'standup' && previousType !== 'standup' && form.repeat === 'none') {
      form.repeat = 'weekdays'
    }
    if (type === 'sprint_review' && !form.sprintId && sprints.value?.length) {
      form.sprintId = defaultSprint(sprints.value)
    }
    previousType = type
  },
)
watch(sprints, (list) => {
  if (isTemplate.value) return
  if (form.meetingType === 'sprint_review' && !form.sprintId && list?.length) form.sprintId = defaultSprint(list)
})

// ---------- Start from a template (a new meeting) ----------
const showsStartFrom = computed(() => !isTemplate.value && !isEdit.value && showsType.value && props.templates.length > 0)

/** Fills the form in from a template: everything but the date. */
function applyTemplate(template) {
  const values = meetingFormFromTemplate(template, {
    memberIds: props.members.map((user) => user.id),
    time: form.time,
  })
  previousType = values.meetingType
  Object.assign(form, { ...values, agendaItems: values.agendaItems.map(withUid) })
  if (values.meetingType === 'sprint_review' && sprints.value?.length) form.sprintId = defaultSprint(sprints.value)
  zones.value = timeZoneOptions(form.timeZone)
  startFrom.value = template.id
}

async function chooseStartFrom(event) {
  const id = event.target.value
  const template = props.templates.find((item) => item.id === id)
  if (!template) {
    startFrom.value = ''
    return
  }
  if (isDirty.value) {
    const ok = await confirm.ask({
      title: `Fill the form in from “${template.name}”?`,
      message: 'It replaces what you entered, except the date.',
      confirmLabel: 'Use template',
      cancelLabel: 'Keep what I entered',
    })
    if (!ok) {
      event.target.value = startFrom.value
      return
    }
  }
  applyTemplate(template)
}

// ---------- Agenda ----------
async function addAgendaItem() {
  form.agendaItems.push(withUid(emptyAgendaItem()))
  await nextTick()
  document.getElementById(agendaFieldId(form.agendaItems.length - 1, 'title'))?.focus()
}

/** Sets the screen-reader message (cleared first, so the same words are read out again). */
async function announce(message) {
  agendaAnnouncement.value = ''
  await nextTick()
  agendaAnnouncement.value = message
}

const itemName = (item, index) => item.title.trim() || `Item ${index + 1}`

async function removeAgendaItem(index) {
  const [removed] = form.agendaItems.splice(index, 1)
  announce(`Removed ${itemName(removed, index)}.`)
  await nextTick()
  const next = Math.min(index, form.agendaItems.length - 1)
  document.getElementById(next >= 0 ? agendaFieldId(next, 'title') : 'meeting-add-agenda-item')?.focus()
}

async function moveAgendaItemBy(index, delta) {
  form.agendaItems = moveAgendaItem(form.agendaItems, index, delta)
  const target = index + delta
  announce(`Moved ${itemName(form.agendaItems[target], target)} to position ${target + 1} of ${form.agendaItems.length}.`)
  await nextTick()
  // Keep the focus on the moved item: on the same button, or the other one at the top or bottom.
  const same = document.getElementById(agendaFieldId(target, delta < 0 ? 'up' : 'down'))
  ;(same && !same.disabled ? same : document.getElementById(agendaFieldId(target, delta < 0 ? 'down' : 'up')))?.focus()
}

/** Enter in an item's title goes to the next item (adding one at the end) instead of saving the meeting. */
function nextAgendaItem(index) {
  if (index < form.agendaItems.length - 1) document.getElementById(agendaFieldId(index + 1, 'title'))?.focus()
  else if (form.agendaItems.length < AGENDA_ITEMS_MAX) addAgendaItem()
}

/** The element to focus for an error key: a field, an agenda item's input, or the Add button. */
function fieldIdForError(key) {
  const item = key.match(/^agendaItems\.(\d+)\.(title|description|durationMinutes)$/)
  if (item) return agendaFieldId(Number(item[1]), item[2])
  if (key === 'agendaItems') return 'meeting-add-agenda-item'
  return FIELD_ELEMENT_IDS[key]
}

/** Editing: only a changed start, zone or repeat has to be in the future (as on the server). */
const timeChanged = computed(() => {
  if (!props.meeting) return true
  const start = startInstant(form)
  return (
    start !== new Date(props.meeting.startsAt).getTime() ||
    form.timeZone !== props.meeting.timeZone ||
    form.repeat !== props.meeting.repeat
  )
})

const validate = () =>
  isTemplate.value
    ? validateTemplateForm(form, { memberIds: props.members.map((user) => user.id) })
    : {
        ...validateMeetingForm(form, { memberIds: props.members.map((user) => user.id), timeChanged: timeChanged.value }),
        ...(showsType.value && sprints.value ? validateMeetingType(form, sprints.value) : {}),
      }

watch(
  form,
  () => {
    if (submitted.value) errors.value = validate()
  },
  { deep: true },
)

async function handleSubmit() {
  submitted.value = true
  errors.value = validate()
  if (Object.keys(errors.value).length) {
    await nextTick()
    focusFirstError()
    return
  }

  saving.value = true
  saveError.value = ''
  try {
    await props.submit(
      isTemplate.value
        ? toTemplatePayload(form)
        : { ...toMeetingPayload(form), ...(showsType.value ? meetingTypeFields(form) : {}) },
    )
    initialSnapshot.value = JSON.stringify(form)
    emit('close')
  } catch (err) {
    errors.value = err?.errors ?? {}
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

/** Focuses the first field with an error, in the order the form shows them. */
function focusFirstError() {
  const ids = Object.keys(errors.value).map(fieldIdForError).filter(Boolean)
  const elements = ids.map((id) => document.getElementById(id)).filter(Boolean)
  elements.sort((a, b) => (a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING ? -1 : 1))
  elements[0]?.focus()
}

const confirmDiscard = useDiscardConfirm()

async function confirmClose() {
  if (saving.value) return false
  const what = isTemplate.value ? 'Discard this template?' : 'Discard this meeting?'
  return !isDirty.value || (await confirmDiscard(isEdit.value ? 'Discard your changes?' : what))
}

async function cancel() {
  if (await confirmClose()) emit('close')
}
</script>

<template>
  <BaseDialog
    :open="open"
    :title="dialogTitle"
    :before-close="confirmClose"
    @close="emit('close')"
  >
    <form id="meeting-form" novalidate @submit.prevent="handleSubmit">
      <p v-if="isTemplate" class="meeting-form__intro">
        A meeting setup {{ project.name }} can schedule from: everything but the date. Meetings scheduled from it
        keep no link to it, so changing it later changes none of them.
      </p>
      <p v-else class="meeting-form__intro">
        A meeting of {{ project.name }}. The people invited are notified now and reminded 10 minutes before it starts.
      </p>
      <p class="form-required-note">Fields marked <span aria-hidden="true">*</span> are required.</p>

      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <fieldset class="form-fieldset" :disabled="saving">
        <div class="form-grid">
          <FormField
            v-if="showsStartFrom"
            id="meeting-start-from"
            label="Start from"
            hint="A template of this project fills the form in. You choose the date."
            class="form-grid__full"
          >
            <template #default="{ describedBy }">
              <select
                id="meeting-start-from"
                class="form-control"
                :value="startFrom"
                :aria-describedby="describedBy"
                @change="chooseStartFrom"
              >
                <option value="">A blank meeting</option>
                <option v-for="item in templates" :key="item.id" :value="item.id">{{ item.name }}</option>
              </select>
            </template>
          </FormField>

          <template v-if="isTemplate">
            <FormField
              id="meeting-template-name"
              label="Template name"
              :hint="`${form.name.length} / ${TEMPLATE_NAME_MAX}`"
              :error="errors.name"
              required
              class="form-grid__full"
            >
              <template #default="{ describedBy, invalid }">
                <input
                  id="meeting-template-name"
                  v-model="form.name"
                  class="form-control"
                  type="text"
                  autocomplete="off"
                  placeholder="Weekly client sync"
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                  aria-required="true"
                />
              </template>
            </FormField>
            <FormField
              id="meeting-template-purpose"
              label="What it’s for"
              :hint="`Optional. ${form.purpose.length} / ${TEMPLATE_PURPOSE_MAX}`"
              :error="errors.purpose"
              class="form-grid__full"
            >
              <template #default="{ describedBy, invalid }">
                <input
                  id="meeting-template-purpose"
                  v-model="form.purpose"
                  class="form-control"
                  type="text"
                  autocomplete="off"
                  placeholder="When to use this template."
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                />
              </template>
            </FormField>
          </template>

          <FormField
            id="meeting-title"
            :label="isTemplate ? 'Meeting title' : 'Title'"
            :hint="`${form.title.length} / ${MEETING_TITLE_MAX}`"
            :error="errors.title"
            required
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <input
                id="meeting-title"
                v-model="form.title"
                class="form-control"
                type="text"
                autocomplete="off"
                placeholder="Daily standup"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                aria-required="true"
              />
            </template>
          </FormField>

          <FormField
            v-if="showsType"
            id="meeting-type"
            label="Kind of meeting"
            :hint="
              isTemplate
                ? 'A Sprint Review’s sprint is chosen when it’s scheduled.'
                : isEdit
                  ? 'Changing it keeps the agenda and what was recorded.'
                  : 'Daily Standups, Bug Reviews and Sprint Reviews start with their own agenda.'
            "
            :error="errors.meetingType"
            required
            :class="form.meetingType === 'sprint_review' && !isTemplate ? '' : 'form-grid__full'"
          >
            <template #default="{ describedBy, invalid }">
              <select
                id="meeting-type"
                v-model="form.meetingType"
                class="form-control"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              >
                <option v-for="type in MEETING_TYPES" :key="type.key" :value="type.key">{{ type.label }}</option>
              </select>
            </template>
          </FormField>

          <FormField
            v-if="showsType && form.meetingType === 'sprint_review' && !isTemplate"
            id="meeting-sprint"
            label="Sprint"
            :hint="sprints && !sprints.length ? 'This project has no sprints yet.' : 'The sprint this review is about.'"
            :error="errors.sprintId"
            required
          >
            <template #default="{ describedBy, invalid }">
              <select
                id="meeting-sprint"
                v-model="form.sprintId"
                class="form-control"
                :disabled="!sprints || !sprints.length"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                aria-required="true"
              >
                <option value="" disabled>
                  {{ sprints ? 'Choose a sprint' : sprintsError ? 'Couldn’t load the sprints' : 'Loading sprints…' }}
                </option>
                <option v-for="sprint in sprints ?? []" :key="sprint.id" :value="sprint.id">
                  {{ sprint.name }} ({{ sprint.startDate }} to {{ sprint.endDate }})
                </option>
              </select>
              <p v-if="sprintsError" class="meeting-form__sprints-error" role="alert">
                {{ sprintsError }}
                <button type="button" class="btn btn--ghost btn--sm" @click="loadSprints">Try again</button>
              </p>
            </template>
          </FormField>

          <FormField v-if="!isTemplate" id="meeting-date" label="Date" :error="errors.startsAt" required>
            <template #default="{ describedBy, invalid }">
              <input
                id="meeting-date"
                v-model="form.date"
                class="form-control"
                type="date"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                aria-required="true"
              />
            </template>
          </FormField>

          <FormField
            v-if="isTemplate"
            id="meeting-time"
            label="Usual start time"
            hint="Optional. Filled in when a meeting is scheduled from it."
            :error="errors.startTime"
          >
            <template #default="{ describedBy, invalid }">
              <input
                id="meeting-time"
                v-model="form.time"
                class="form-control"
                type="time"
                step="300"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>
          <FormField v-else id="meeting-time" label="Start time" required>
            <template #default="{ describedBy }">
              <input
                id="meeting-time"
                v-model="form.time"
                class="form-control"
                type="time"
                step="300"
                :aria-describedby="describedBy"
                aria-required="true"
              />
            </template>
          </FormField>

          <FormField
            id="meeting-zone"
            label="Time zone"
            hint="Repeats keep this local time, also when the clocks change."
            :error="errors.timeZone"
            required
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <select
                id="meeting-zone"
                v-model="form.timeZone"
                class="form-control"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              >
                <option v-for="zone in zones" :key="zone" :value="zone">{{ zone.replaceAll('_', ' ') }}</option>
              </select>
            </template>
          </FormField>

          <FormField id="meeting-duration" label="Length" :error="errors.durationMinutes" required>
            <template #default="{ describedBy, invalid }">
              <select
                id="meeting-duration"
                v-model.number="form.durationMinutes"
                class="form-control"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              >
                <option v-for="minutes in durations" :key="minutes" :value="minutes">{{ formatDuration(minutes) }}</option>
              </select>
            </template>
          </FormField>

          <FormField id="meeting-repeat" label="Repeats" :error="errors.repeat" required>
            <template #default="{ describedBy, invalid }">
              <select
                id="meeting-repeat"
                v-model="form.repeat"
                class="form-control"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              >
                <option v-for="option in REPEAT_OPTIONS" :key="option.value" :value="option.value">
                  {{ option.label }}
                </option>
              </select>
            </template>
          </FormField>

          <fieldset class="meeting-form__invite form-grid__full">
            <legend class="field-legend">Who’s invited <span aria-hidden="true">*</span></legend>
            <label class="meeting-form__choice">
              <input v-model="form.allMembers" type="radio" name="meeting-invite" :value="true" />
              Everyone on the project
              <span class="meeting-form__muted">(as it is when the meeting happens)</span>
            </label>
            <label class="meeting-form__choice">
              <input v-model="form.allMembers" type="radio" name="meeting-invite" :value="false" />
              Only the people I choose
            </label>
            <MemberChecklist
              v-if="!form.allMembers"
              v-model="form.attendeeIds"
              :users="members"
              :current-user-id="currentUserId"
              first-id="meeting-attendees-first"
            />
            <p v-if="errors.attendeeIds" class="meeting-form__error" role="alert">{{ errors.attendeeIds }}</p>
          </fieldset>

          <FormField
            id="meeting-agenda"
            label="Description"
            :hint="`Optional. ${form.agenda.length} / ${MEETING_AGENDA_MAX}`"
            :error="errors.agenda"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <textarea
                id="meeting-agenda"
                v-model="form.agenda"
                class="form-control"
                rows="2"
                placeholder="What the meeting is for."
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <fieldset class="agenda-fieldset form-grid__full" aria-describedby="meeting-agenda-help">
            <legend class="field-legend">Agenda</legend>
            <p id="meeting-agenda-help" class="agenda-help">
              Optional. Up to {{ AGENDA_ITEMS_MAX }} topics, in the order you’ll take them, with the minutes each
              needs.
            </p>

            <p v-if="!form.agendaItems.length" class="agenda-empty">No agenda items yet.</p>
            <ol v-else class="agenda-list">
              <li v-for="(item, index) in form.agendaItems" :key="item.uid" class="agenda-item">
                <div class="agenda-item__header">
                  <span class="agenda-item__number">Item {{ index + 1 }}</span>
                  <div class="agenda-item__controls">
                    <button
                      :id="agendaFieldId(index, 'up')"
                      type="button"
                      class="icon-btn agenda-item__control"
                      :aria-label="`Move item ${index + 1} up`"
                      :disabled="index === 0"
                      @click="moveAgendaItemBy(index, -1)"
                    >
                      <AppIcon name="chevron-up" :size="18" />
                    </button>
                    <button
                      :id="agendaFieldId(index, 'down')"
                      type="button"
                      class="icon-btn agenda-item__control"
                      :aria-label="`Move item ${index + 1} down`"
                      :disabled="index === form.agendaItems.length - 1"
                      @click="moveAgendaItemBy(index, 1)"
                    >
                      <AppIcon name="chevron-down" :size="18" />
                    </button>
                    <button
                      type="button"
                      class="icon-btn agenda-item__control"
                      :aria-label="`Remove item ${index + 1}`"
                      @click="removeAgendaItem(index)"
                    >
                      <AppIcon name="trash" :size="16" />
                    </button>
                  </div>
                </div>

                <div class="agenda-item__fields">
                  <FormField
                    :id="agendaFieldId(index, 'title')"
                    :label="`Title (item ${index + 1})`"
                    :hint="`${item.title.length} / ${AGENDA_ITEM_TITLE_MAX}`"
                    :error="errors[`agendaItems.${index}.title`]"
                    required
                    class="agenda-item__title"
                  >
                    <template #default="{ describedBy, invalid }">
                      <input
                        :id="agendaFieldId(index, 'title')"
                        v-model="item.title"
                        class="form-control"
                        type="text"
                        autocomplete="off"
                        placeholder="Review blockers"
                        enterkeyhint="next"
                        :aria-describedby="describedBy"
                        :aria-invalid="invalid"
                        aria-required="true"
                        @keydown.enter.prevent="nextAgendaItem(index)"
                      />
                    </template>
                  </FormField>
                  <FormField
                    :id="agendaFieldId(index, 'durationMinutes')"
                    :label="`Minutes (item ${index + 1})`"
                    hint="Optional"
                    :error="errors[`agendaItems.${index}.durationMinutes`]"
                    class="agenda-item__minutes"
                  >
                    <template #default="{ describedBy, invalid }">
                      <input
                        :id="agendaFieldId(index, 'durationMinutes')"
                        v-model="item.minutes"
                        class="form-control"
                        type="text"
                        inputmode="numeric"
                        autocomplete="off"
                        placeholder="10"
                        :aria-describedby="describedBy"
                        :aria-invalid="invalid"
                      />
                    </template>
                  </FormField>
                  <FormField
                    :id="agendaFieldId(index, 'description')"
                    :label="`Details (item ${index + 1})`"
                    :hint="`Optional. ${item.description.length} / ${AGENDA_ITEM_DESCRIPTION_MAX}`"
                    :error="errors[`agendaItems.${index}.description`]"
                    class="agenda-item__description"
                  >
                    <template #default="{ describedBy, invalid }">
                      <textarea
                        :id="agendaFieldId(index, 'description')"
                        v-model="item.description"
                        class="form-control agenda-item__textarea"
                        rows="2"
                        placeholder="What to discuss or decide."
                        :aria-describedby="describedBy"
                        :aria-invalid="invalid"
                      />
                    </template>
                  </FormField>
                </div>
              </li>
            </ol>

            <p v-if="errors.agendaItems" class="field-error-text">
              <AppIcon name="alert" :size="14" />
              {{ errors.agendaItems }}
            </p>

            <div class="agenda-footer">
              <button
                id="meeting-add-agenda-item"
                type="button"
                class="btn btn--secondary btn--sm"
                :disabled="form.agendaItems.length >= AGENDA_ITEMS_MAX"
                @click="addAgendaItem"
              >
                <AppIcon name="plus" :size="14" />
                Add agenda item
              </button>
              <p
                v-if="agendaTotals.total"
                class="agenda-total"
                :class="{ 'is-over': agendaTotals.over }"
              >
                {{
                  agendaTotals.over
                    ? `The items add up to ${formatDuration(agendaTotals.total)}, longer than the meeting (${formatDuration(form.durationMinutes)}).`
                    : `The items add up to ${formatDuration(agendaTotals.total)} of ${formatDuration(form.durationMinutes)}.`
                }}
              </p>
            </div>
            <p class="visually-hidden" aria-live="polite">{{ agendaAnnouncement }}</p>
          </fieldset>

          <FormField
            id="meeting-url"
            label="Its own call link"
            :hint="
              projectHasLink
                ? 'Optional. Leave it empty to use the project’s call link. Google Meet, Microsoft Teams, Zoom or Jitsi.'
                : 'Optional: the project has no call link. Google Meet, Microsoft Teams, Zoom or Jitsi.'
            "
            :error="errors.url"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <input
                id="meeting-url"
                v-model="form.url"
                class="form-control"
                type="url"
                inputmode="url"
                autocomplete="off"
                spellcheck="false"
                placeholder="https://zoom.us/j/…"
                :maxlength="MEETING_URL_MAX"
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
      <button type="submit" form="meeting-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Saving…' : isEdit ? 'Save changes' : isTemplate ? 'Save template' : 'Schedule meeting' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.meeting-form__intro {
  margin-bottom: var(--space-2);
  color: var(--color-text-secondary);
}

.meeting-form__invite {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  border: 0;
}

.meeting-form__choice {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.meeting-form__muted {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.meeting-form__error {
  color: var(--tone-red-fg);
  font-size: var(--text-sm);
}

.meeting-form__sprints-error {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-1);
  color: var(--tone-red-fg);
  font-size: var(--text-sm);
}

/* ---------- Agenda ---------- */
.agenda-fieldset {
  min-width: 0;
  margin: 0;
  padding: var(--space-4) 0 0;
  border: 0;
  border-top: 1px solid var(--color-border);
}

.agenda-help {
  margin-bottom: var(--space-3);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.agenda-empty {
  margin-bottom: var(--space-3);
  padding: var(--space-3);
  border: 1px dashed var(--color-border);
  border-radius: var(--radius-md);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  text-align: center;
}

.agenda-list {
  display: grid;
  gap: var(--space-3);
  margin: 0 0 var(--space-3);
  padding: 0;
  list-style: none;
}

.agenda-item {
  min-width: 0;
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.agenda-item__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  margin: -4px 0 var(--space-2);
}

.agenda-item__number {
  color: var(--color-gray-700);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.agenda-item__controls {
  display: flex;
  gap: var(--space-1);
}

.agenda-item__control:disabled {
  opacity: 0.4;
}

.agenda-item__control:disabled:hover {
  background: transparent;
}

.agenda-item__fields {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 140px;
  gap: var(--space-3);
}

.agenda-item__description {
  grid-column: 1 / -1;
}

.agenda-item__textarea {
  min-height: 64px;
}

.agenda-footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-4);
}

.agenda-total {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.agenda-total.is-over {
  color: var(--tone-amber-fg);
}

.agenda-fieldset .field-error-text {
  margin: 0 0 var(--space-3);
}

/* Phones and small tablets: bigger touch targets for moving and removing. */
@media (max-width: 559px) {
  .agenda-item__control {
    width: 44px;
    height: 44px;
  }
}

/* A phone: the title and the minutes each take a line. */
@media (max-width: 479px) {
  .agenda-item__fields {
    grid-template-columns: minmax(0, 1fr);
  }

  .agenda-item__minutes {
    max-width: 160px;
  }
}
</style>
