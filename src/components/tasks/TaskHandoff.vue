<script setup>
/*
 * In the task details panel (stories and tasks): the Dev → QA handoff. What changed, how to
 * test it, where, and anything else, so QA doesn't have to ask. Anyone who can see the task
 * reads it; whoever may edit the task writes it, right here (no dialog on top of the panel).
 * "What changed" starts from the task's pull requests when you can see them. Updates live.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import FormField from '@/components/base/FormField.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { getEnvironmentMeta } from '@/constants/releaseMeta.js'
import { fetchTaskHandoff, saveTaskHandoff } from '@/services/handoffService.js'
import { fetchTaskGitLinks } from '@/services/releaseService.js'
import { useToastStore } from '@/stores/toastStore.js'
import { formatDateTime, formatRelativeTime } from '@/utils/dates.js'
import {
  HANDOFF_ENVIRONMENTS,
  HANDOFF_NOTES_MAX,
  draftWhatChanged,
  toHandoffPayload,
  validateHandoffForm,
} from '@/utils/handoffValidation.js'

const props = defineProps({
  task: { type: Object, required: true },
  usersById: { type: Object, default: () => ({}) },
  /** May write it (may edit the task). */
  canEdit: { type: Boolean, default: false },
  /** Releases is theirs here, so the task's pull requests can start the draft. */
  canSeeGitLinks: { type: Boolean, default: false },
})

const toast = useToastStore()

const { data: handoff, status, reload, refreshSoon } = useAsyncData(
  () => props.task.id,
  (taskId) => fetchTaskHandoff(taskId),
)

useLiveEvents((event) => {
  if ((event.type === 'handoff.saved' && event.data.taskId === props.task.id) || event.type === 'resync') refreshSoon()
})

const writtenBy = computed(() => (handoff.value ? props.usersById[handoff.value.writtenById]?.name ?? 'Someone' : ''))
// Waiting for QA (or about to be) without a handoff: say so.
const missingForQa = computed(() => !handoff.value && ['in_review', 'qa'].includes(props.task.status))

// ---------- Writing it ----------
const editing = ref(false)
const form = reactive({ whatChanged: '', howToTest: '', environment: '', notes: '' })
const errors = ref({})
const submitted = ref(false)
const saving = ref(false)
const saveError = ref('')
const FIELD_ELEMENT_IDS = { whatChanged: 'handoff-what', howToTest: 'handoff-how', notes: 'handoff-notes' }

async function startEditing() {
  const current = handoff.value
  Object.assign(form, {
    whatChanged: current?.whatChanged ?? '',
    howToTest: current?.howToTest ?? '',
    environment: current?.environment ?? '',
    notes: current?.notes ?? '',
  })
  errors.value = {}
  submitted.value = false
  saveError.value = ''
  editing.value = true
  if (!current && props.canSeeGitLinks) {
    try {
      const draft = draftWhatChanged(await fetchTaskGitLinks(props.task.id))
      if (draft && !form.whatChanged) form.whatChanged = draft
    } catch {
      // Only a head start: the form works without it.
    }
  }
  await nextTick()
  document.getElementById('handoff-what')?.focus()
}

watch(
  form,
  () => {
    if (submitted.value) errors.value = validateHandoffForm(form)
  },
  { deep: true },
)

// Another task opened in the same panel: drop the unsaved form.
watch(
  () => props.task.id,
  () => {
    editing.value = false
  },
)

async function save() {
  submitted.value = true
  errors.value = validateHandoffForm(form)
  const firstInvalid = Object.keys(FIELD_ELEMENT_IDS).find((field) => errors.value[field])
  if (firstInvalid) {
    await nextTick()
    document.getElementById(FIELD_ELEMENT_IDS[firstInvalid])?.focus()
    return
  }
  saving.value = true
  saveError.value = ''
  try {
    handoff.value = await saveTaskHandoff(props.task.id, toHandoffPayload(form))
    editing.value = false
    toast.success(`Handed ${props.task.key} over to QA.`)
  } catch (err) {
    errors.value = err?.errors ?? {}
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <section class="handoff" aria-labelledby="task-details-handoff">
    <div class="handoff__head">
      <h3 id="task-details-handoff" class="handoff__title">QA handoff</h3>
      <button
        v-if="canEdit && !editing && status === 'success'"
        type="button"
        class="btn btn--ghost btn--sm"
        @click="startEditing"
      >
        <AppIcon :name="handoff ? 'pencil' : 'plus'" :size="14" />
        {{ handoff ? 'Edit' : 'Write handoff' }}
      </button>
    </div>

    <p v-if="status === 'loading' || status === 'idle'" class="handoff__muted">Loading…</p>
    <p v-else-if="status === 'error'" class="handoff__muted">
      Couldn’t load the handoff.
      <button type="button" class="btn btn--ghost btn--sm" @click="reload">Try again</button>
    </p>

    <form v-else-if="editing" class="handoff__form" novalidate @submit.prevent="save">
      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>
      <fieldset class="form-fieldset handoff__group" :disabled="saving">
        <FormField id="handoff-what" label="What changed" :error="errors.whatChanged" required>
          <template #default="{ describedBy, invalid }">
            <textarea
              id="handoff-what"
              v-model="form.whatChanged"
              class="form-control"
              rows="3"
              placeholder="e.g. New invoice table with sorting by date and amount."
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
            />
          </template>
        </FormField>
        <FormField id="handoff-how" label="How to test it" :error="errors.howToTest" required>
          <template #default="{ describedBy, invalid }">
            <textarea
              id="handoff-how"
              v-model="form.howToTest"
              class="form-control"
              rows="3"
              placeholder="e.g. Sign in as a customer with invoices, open Billing → Invoices, sort by amount."
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
            />
          </template>
        </FormField>
        <fieldset class="form-fieldset handoff__choice">
          <legend class="field-legend">Where to test</legend>
          <label class="handoff__option">
            <input v-model="form.environment" type="radio" name="handoff-environment" value="" />
            Not said
          </label>
          <label v-for="environment in HANDOFF_ENVIRONMENTS" :key="environment.key" class="handoff__option">
            <input v-model="form.environment" type="radio" name="handoff-environment" :value="environment.key" />
            {{ environment.label }}
          </label>
          <p v-if="errors.environment" class="field-error-text" role="alert">{{ errors.environment }}</p>
        </fieldset>
        <FormField
          id="handoff-notes"
          label="Notes"
          :hint="`Optional: test data, accounts, known gaps. ${form.notes.length} / ${HANDOFF_NOTES_MAX}`"
          :error="errors.notes"
        >
          <template #default="{ describedBy, invalid }">
            <textarea
              id="handoff-notes"
              v-model="form.notes"
              class="form-control"
              rows="2"
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
            />
          </template>
        </FormField>
      </fieldset>
      <div class="handoff__actions">
        <button type="button" class="btn btn--secondary btn--sm" :disabled="saving" @click="editing = false">Cancel</button>
        <button type="submit" class="btn btn--primary btn--sm" :disabled="saving">
          {{ saving ? 'Saving…' : 'Save handoff' }}
        </button>
      </div>
    </form>

    <div v-else-if="handoff" class="handoff__body">
      <p class="handoff__meta">
        <BaseBadge v-if="handoff.environment" :tone="getEnvironmentMeta(handoff.environment).tone">
          Test on {{ getEnvironmentMeta(handoff.environment).label }}
        </BaseBadge>
        <span>
          {{ writtenBy }} ·
          <time :datetime="handoff.writtenAt" :title="formatDateTime(handoff.writtenAt)">
            {{ formatRelativeTime(handoff.writtenAt) }}
          </time>
        </span>
      </p>
      <dl class="handoff__fields">
        <div>
          <dt>What changed</dt>
          <dd>{{ handoff.whatChanged }}</dd>
        </div>
        <div>
          <dt>How to test it</dt>
          <dd>{{ handoff.howToTest }}</dd>
        </div>
        <div v-if="handoff.notes">
          <dt>Notes</dt>
          <dd>{{ handoff.notes }}</dd>
        </div>
      </dl>
    </div>

    <p v-else-if="missingForQa" class="handoff__missing">
      <AppIcon name="alert" :size="14" />
      <span>
        No handoff yet.
        <template v-if="canEdit">Tell QA what changed and how to test it, so they don’t have to ask.</template>
        <template v-else>The developer hasn’t said what changed or how to test it.</template>
      </span>
    </p>
    <p v-else class="handoff__muted">
      Before this goes to QA, the developer writes what changed and how to test it.
    </p>
  </section>
</template>

<style scoped>
.handoff__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
}

.handoff__title {
  font-size: var(--text-md);
}

.handoff__muted {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.handoff__missing {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
  font-size: var(--text-sm);
}

.handoff__missing > .app-icon {
  flex-shrink: 0;
  margin-top: 3px;
}

.handoff__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.handoff__fields {
  display: grid;
  gap: var(--space-3);
  margin: 0;
}

.handoff__fields dt {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.handoff__fields dd {
  margin: 2px 0 0;
  font-size: var(--text-sm);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.handoff__form {
  display: grid;
  gap: var(--space-3);
}

.handoff__group {
  display: grid;
  gap: var(--space-3);
}

.handoff__choice {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-4);
}

.handoff__choice .field-legend,
.handoff__choice .field-error-text {
  width: 100%;
}

.handoff__option {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 32px;
  font-size: var(--text-sm);
}

.handoff__actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
}
</style>
