<script setup>
/*
 * Schedule or edit a meeting: title, date and time in a time zone (yours by default; repeats keep
 * that local time), length, repeat, who's invited, agenda and an optional link of its own (else the
 * project's call link). Validation runs on submit, then live while fixing. `submit` saves and
 * throws on failure (the API's field errors are shown at their fields).
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import FormField from '@/components/base/FormField.vue'
import MemberChecklist from '@/components/base/MemberChecklist.vue'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import { MEETING_URL_MAX, isSafeMeetingLink } from '@/utils/meetingLink.js'
import {
  DURATION_OPTIONS,
  MEETING_AGENDA_MAX,
  MEETING_TITLE_MAX,
  REPEAT_OPTIONS,
  dateAndTimeIn,
  localTimeZone,
  startInstant,
  timeZoneOptions,
  toMeetingPayload,
  validateMeetingForm,
} from '@/utils/meetingValidation.js'
import { formatDuration } from '@/utils/meetings.js'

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
})

const emit = defineEmits(['close'])

const FIELD_ELEMENT_IDS = {
  title: 'meeting-title',
  startsAt: 'meeting-date',
  timeZone: 'meeting-zone',
  durationMinutes: 'meeting-duration',
  repeat: 'meeting-repeat',
  attendeeIds: 'meeting-attendees-first',
  agenda: 'meeting-agenda',
  url: 'meeting-url',
}

const isEdit = computed(() => Boolean(props.meeting))
const form = reactive({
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
    const meeting = props.meeting
    const zone = meeting?.timeZone ?? localTimeZone()
    const { date, time } = dateAndTimeIn(meeting?.startsAt ?? nextHalfHour(), zone)
    Object.assign(form, {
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
    })
    zones.value = timeZoneOptions(zone)
    initialSnapshot.value = JSON.stringify(form)
    errors.value = {}
    submitted.value = false
    saveError.value = ''
  },
  { immediate: true },
)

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
  validateMeetingForm(form, { memberIds: props.members.map((user) => user.id), timeChanged: timeChanged.value })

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
  const firstInvalidField = Object.keys(FIELD_ELEMENT_IDS).find((field) => errors.value[field])
  if (firstInvalidField) {
    await nextTick()
    document.getElementById(FIELD_ELEMENT_IDS[firstInvalidField])?.focus()
    return
  }

  saving.value = true
  saveError.value = ''
  try {
    await props.submit(toMeetingPayload(form))
    initialSnapshot.value = JSON.stringify(form)
    emit('close')
  } catch (err) {
    errors.value = err?.errors ?? {}
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

const confirmDiscard = useDiscardConfirm()

async function confirmClose() {
  if (saving.value) return false
  return !isDirty.value || (await confirmDiscard(isEdit.value ? 'Discard your changes?' : 'Discard this meeting?'))
}

async function cancel() {
  if (await confirmClose()) emit('close')
}
</script>

<template>
  <BaseDialog
    :open="open"
    :title="isEdit ? `Edit ${meeting.title}` : 'Schedule a meeting'"
    :before-close="confirmClose"
    @close="emit('close')"
  >
    <form id="meeting-form" novalidate @submit.prevent="handleSubmit">
      <p class="meeting-form__intro">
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
            id="meeting-title"
            label="Title"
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

          <FormField id="meeting-date" label="Date" :error="errors.startsAt" required>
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

          <FormField id="meeting-time" label="Start time" required>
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
            label="Agenda"
            :hint="`Optional. ${form.agenda.length} / ${MEETING_AGENDA_MAX}`"
            :error="errors.agenda"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <textarea
                id="meeting-agenda"
                v-model="form.agenda"
                class="form-control"
                rows="3"
                placeholder="Yesterday, today, blockers."
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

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
        {{ saving ? 'Saving…' : isEdit ? 'Save changes' : 'Schedule meeting' }}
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
</style>
