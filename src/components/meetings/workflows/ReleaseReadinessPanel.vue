<script setup>
/*
 * A Sprint Review's release readiness: the current assessment (the newest; older ones are kept as
 * history), recording a new one (whoever may schedule meetings) and approving the current one
 * (whoever may plan releases). An assessment is what people concluded from the sprint's facts: it is
 * never worked out from the counts, and it never changes a release or a deployment. `record` and
 * `approve` save and throw on failure.
 */
import { computed, nextTick, reactive, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import FormField from '@/components/base/FormField.vue'
import {
  READINESS_NOTES,
  READINESS_NOTES_MAX,
  READINESS_RESULTS,
  READINESS_TEXT_MAX,
  getReadinessMeta,
} from '@/constants/meetingTypes.js'

const props = defineProps({
  assessments: { type: Array, default: () => [] },
  canAssess: { type: Boolean, default: false },
  canApprove: { type: Boolean, default: false },
  usersById: { type: Object, default: () => ({}) },
  record: { type: Function, required: true },
  approve: { type: Function, required: true },
})

const current = computed(() => props.assessments.find((assessment) => assessment.current) ?? null)
const history = computed(() => props.assessments.filter((assessment) => !assessment.current))
const nameOf = (id) => props.usersById[id]?.name ?? 'Someone'
const when = (iso) => new Date(iso).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })

// ---------- Recording ----------
const recording = ref(false)
const emptyForm = () => ({
  result: '',
  justification: '',
  concerns: '',
  ...Object.fromEntries(READINESS_NOTES.map((note) => [note.key, ''])),
})
const form = reactive(emptyForm())
const errors = ref({})
const saving = ref(false)
const saveError = ref('')

/** After a form closes: back to the button that opened it (or the section's heading). */
async function focusStart() {
  await nextTick()
  ;(document.getElementById('readiness-record') ?? document.getElementById('readiness-title'))?.focus()
}

function stopRecording() {
  recording.value = false
  focusStart()
}

function startRecording() {
  Object.assign(form, emptyForm())
  errors.value = {}
  saveError.value = ''
  recording.value = true
  requestAnimationFrame(() => document.querySelector('input[name="readiness-result"]')?.focus())
}

async function save() {
  const problems = {}
  if (!form.result) problems.result = 'Choose the assessment’s result.'
  if (!form.justification.trim()) problems.justification = 'Say why: what the team based this on.'
  if (form.result === 'ready_with_known_issues' && !form.concerns.trim()) problems.concerns = 'List the known issues.'
  errors.value = problems
  saveError.value = ''
  if (Object.keys(problems).length) {
    await nextTick()
    const first = problems.result ? document.querySelector('input[name="readiness-result"]') : document.getElementById(
      problems.justification ? 'readiness-justification' : 'readiness-concerns',
    )
    first?.focus()
    return
  }
  saving.value = true
  try {
    await props.record(Object.fromEntries(Object.entries(form).map(([key, value]) => [key, value.trim()])))
    stopRecording()
  } catch (err) {
    errors.value = err?.errors ?? {}
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

// ---------- Approving ----------
const approving = ref(false)
const approvalNotes = ref('')
const approveError = ref('')
const approvingBusy = ref(false)
function startApproving() {
  approvalNotes.value = ''
  approveError.value = ''
  approving.value = true
  nextTick(() => document.getElementById('readiness-approval-notes')?.focus())
}
function stopApproving() {
  approving.value = false
  approvalNotes.value = ''
  nextTick(() => document.getElementById('readiness-title')?.focus())
}
async function saveApproval() {
  if (approvingBusy.value) return
  approveError.value = ''
  approvingBusy.value = true
  try {
    await props.approve(current.value, approvalNotes.value.trim())
    stopApproving()
  } catch (err) {
    approveError.value = err?.errors?.notes || err?.message || 'Something went wrong. Please try again.'
  } finally {
    approvingBusy.value = false
  }
}
</script>

<template>
  <section class="readiness" aria-labelledby="readiness-title">
    <div class="readiness__header">
      <h4 id="readiness-title" class="readiness__title" tabindex="-1">Release readiness</h4>
      <button
        v-if="canAssess && !recording"
        id="readiness-record"
        type="button"
        class="btn btn--secondary btn--sm"
        @click="startRecording"
      >
        <AppIcon name="plus" :size="14" />
        {{ current ? 'Record a new assessment' : 'Record an assessment' }}
      </button>
    </div>
    <p class="readiness__note">
      The team’s assessment, from the facts above. It never changes a release or a deployment, and isn’t decided by
      the task counts. Everyone who sees this meeting reads its result, justification and concerns; the QA and bug
      notes only people who see the QA Center or Issues &amp; Bugs.
    </p>

    <article v-if="current" class="assessment" aria-label="Current assessment">
      <p class="assessment__result">
        <BaseBadge :tone="getReadinessMeta(current.result)?.tone ?? 'neutral'">{{ getReadinessMeta(current.result)?.label }}</BaseBadge>
        <BaseBadge v-if="current.approvedAt" tone="teal" dot>Approved</BaseBadge>
        <BaseBadge v-else tone="amber" dot>Not approved yet</BaseBadge>
      </p>
      <p class="assessment__text">{{ current.justification }}</p>
      <p v-if="current.concerns" class="assessment__text"><strong>Outstanding concerns:</strong> {{ current.concerns }}</p>
      <dl class="assessment__notes">
        <template v-for="note in READINESS_NOTES" :key="note.key">
          <template v-if="current[note.key]">
            <dt>{{ note.label }}</dt>
            <dd class="assessment__text">{{ current[note.key] }}</dd>
          </template>
        </template>
      </dl>
      <p class="assessment__by">
        Assessed by {{ nameOf(current.assessedBy) }}, {{ when(current.assessedAt) }}
        <template v-if="current.approvedAt">
          · approved by {{ nameOf(current.approvedBy) }}, {{ when(current.approvedAt) }}
        </template>
      </p>
      <p v-if="current.approvalNotes" class="assessment__text"><strong>Approval notes:</strong> {{ current.approvalNotes }}</p>

      <div v-if="canApprove && !current.approvedAt" class="assessment__approve">
        <button v-if="!approving" type="button" class="btn btn--primary btn--sm" @click="startApproving">Approve assessment</button>
        <template v-else>
          <label for="readiness-approval-notes" class="assessment__label">Approval notes (optional)</label>
          <textarea
            id="readiness-approval-notes"
            v-model="approvalNotes"
            class="form-control"
            rows="2"
            :maxlength="READINESS_NOTES_MAX"
            :aria-describedby="approveError ? 'readiness-approval-error' : undefined"
          />
          <p v-if="approveError" id="readiness-approval-error" class="field-error-text" role="alert">{{ approveError }}</p>
          <div class="readiness__actions">
            <button type="button" class="btn btn--ghost btn--sm" :disabled="approvingBusy" @click="stopApproving">Cancel</button>
            <button type="button" class="btn btn--primary btn--sm" :disabled="approvingBusy" @click="saveApproval">
              {{ approvingBusy ? 'Approving…' : 'Approve' }}
            </button>
          </div>
        </template>
      </div>
    </article>
    <p v-else-if="!recording" class="readiness__empty">No assessment recorded yet.</p>

    <form v-if="recording" class="readiness__form" novalidate @submit.prevent="save">
      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>
      <fieldset class="form-fieldset readiness__fields" :disabled="saving">
        <fieldset class="readiness__results" :aria-describedby="errors.result ? 'readiness-result-error' : undefined">
          <legend class="field-legend">Result <span aria-hidden="true">*</span></legend>
          <label v-for="option in READINESS_RESULTS" :key="option.key" class="readiness__choice">
            <input v-model="form.result" type="radio" name="readiness-result" :value="option.key" />
            {{ option.label }}
          </label>
          <p v-if="errors.result" id="readiness-result-error" class="field-error-text" role="alert">{{ errors.result }}</p>
        </fieldset>
        <FormField
          id="readiness-justification"
          label="Justification"
          :hint="`${form.justification.length} / ${READINESS_TEXT_MAX}`"
          :error="errors.justification"
          required
        >
          <template #default="{ describedBy, invalid }">
            <textarea
              id="readiness-justification"
              v-model="form.justification"
              class="form-control"
              rows="2"
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
              aria-required="true"
            />
          </template>
        </FormField>
        <FormField
          id="readiness-concerns"
          label="Outstanding concerns"
          :hint="form.result === 'ready_with_known_issues' ? 'Required: the known issues.' : 'Optional'"
          :error="errors.concerns"
        >
          <template #default="{ describedBy, invalid }">
            <textarea
              id="readiness-concerns"
              v-model="form.concerns"
              class="form-control"
              rows="2"
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
            />
          </template>
        </FormField>
        <FormField
          v-for="note in READINESS_NOTES"
          :id="`readiness-${note.key}`"
          :key="note.key"
          :label="note.label"
          :hint="`Optional. ${form[note.key].length} / ${READINESS_NOTES_MAX}`"
          :error="errors[note.key]"
        >
          <template #default="{ describedBy, invalid }">
            <textarea
              :id="`readiness-${note.key}`"
              v-model="form[note.key]"
              class="form-control"
              rows="1"
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
            />
          </template>
        </FormField>
      </fieldset>
      <div class="readiness__actions">
        <button type="button" class="btn btn--ghost btn--sm" :disabled="saving" @click="stopRecording">Cancel</button>
        <button type="submit" class="btn btn--primary btn--sm" :disabled="saving">
          {{ saving ? 'Saving…' : 'Record assessment' }}
        </button>
      </div>
    </form>

    <details v-if="history.length" class="readiness__history">
      <summary>Earlier assessments ({{ history.length }})</summary>
      <ul class="readiness__history-list">
        <li v-for="assessment in history" :key="assessment.id">
          <BaseBadge :tone="getReadinessMeta(assessment.result)?.tone ?? 'neutral'">
            {{ getReadinessMeta(assessment.result)?.label }}
          </BaseBadge>
          <span>{{ nameOf(assessment.assessedBy) }}, {{ when(assessment.assessedAt) }}</span>
          <span v-if="assessment.approvedAt">· approved by {{ nameOf(assessment.approvedBy) }}</span>
          <p class="assessment__text">{{ assessment.justification }}</p>
        </li>
      </ul>
    </details>
  </section>
</template>

<style scoped>
.readiness {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
  font-size: var(--text-sm);
}

.readiness__header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.readiness__title {
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.readiness__note,
.readiness__empty {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.readiness__empty {
  font-size: var(--text-sm);
}

.assessment,
.readiness__form {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
}

.assessment__result {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.assessment__text {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.assessment__notes {
  display: grid;
  grid-template-columns: minmax(150px, max-content) 1fr;
  gap: var(--space-1) var(--space-3);
  margin: 0;
}

.assessment__notes dt {
  color: var(--color-text-secondary);
  font-weight: var(--weight-medium);
}

.assessment__notes dd {
  min-width: 0;
  margin: 0;
}

.assessment__by {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.assessment__approve {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.assessment__label {
  font-weight: var(--weight-medium);
}

.readiness__fields {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.readiness__results {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-4);
  margin: 0;
  padding: 0;
  border: 0;
}

.readiness__choice {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 40px;
}

.readiness__actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
}

.readiness__history summary {
  cursor: pointer;
  color: var(--color-text-secondary);
}

.readiness__history-list {
  display: grid;
  gap: var(--space-2);
  margin: var(--space-2) 0 0;
  padding: 0;
  list-style: none;
}

@media (max-width: 559px) {
  .assessment__notes {
    grid-template-columns: 1fr;
  }
}
</style>
