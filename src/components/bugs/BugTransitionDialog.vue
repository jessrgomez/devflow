<script setup>
/*
 * Confirms a workflow step (triage, send to QA, fail QA...) and asks for its note.
 * Some steps need a note (the API refuses them without one), others take an
 * optional one. `submit(note)` saves and throws on failure.
 */
import { computed, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import FormField from '@/components/base/FormField.vue'
import { getBugActionMeta } from '@/constants/bugMeta.js'
import { BUG_NOTE_MAX, validateTransitionNote } from '@/utils/bugValidation.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  /** The step's key, e.g. 'fail_qa'. */
  action: { type: String, default: '' },
  bugKey: { type: String, default: '' },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const meta = computed(() => getBugActionMeta(props.action))
const note = ref('')
const error = ref('')
const saveError = ref('')
const saving = ref(false)
const submitted = ref(false)

watch(
  () => props.open,
  (open) => {
    if (!open) return
    note.value = ''
    error.value = ''
    saveError.value = ''
    submitted.value = false
  },
)

watch(note, () => {
  if (submitted.value) error.value = validateTransitionNote(props.action, note.value)
})

async function handleSubmit() {
  if (saving.value) return // a second submit while the first is saving would take the step twice
  submitted.value = true
  error.value = validateTransitionNote(props.action, note.value)
  if (error.value) {
    document.getElementById('bug-step-note')?.focus()
    return
  }
  saving.value = true
  saveError.value = ''
  try {
    await props.submit(note.value.trim())
    emit('close')
  } catch (err) {
    saveError.value = err?.message || 'Something went wrong. Please try again.'
    if (err?.errors?.note) error.value = err.errors.note
  } finally {
    saving.value = false
  }
}

function confirmClose() {
  return !saving.value
}
</script>

<template>
  <BaseDialog :open="open" :title="`${meta.title} · ${bugKey}`" :before-close="confirmClose" @close="emit('close')">
    <form id="bug-step-form" novalidate @submit.prevent="handleSubmit">
      <p class="bug-step__description">{{ meta.description }}</p>

      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <FormField
        v-if="meta.note !== 'none'"
        id="bug-step-note"
        :label="meta.noteLabel ?? 'Note'"
        :hint="`${meta.note === 'required' ? 'Required. ' : 'Optional. '}Saved in the bug’s history. ${note.trim().length} / ${BUG_NOTE_MAX}`"
        :error="error"
        :required="meta.note === 'required'"
      >
        <template #default="{ describedBy, invalid }">
          <textarea
            id="bug-step-note"
            v-model="note"
            class="form-control"
            rows="4"
            autofocus
            :disabled="saving"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          />
        </template>
      </FormField>
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="emit('close')">Cancel</button>
      <button
        type="submit"
        form="bug-step-form"
        class="btn"
        :class="meta.danger ? 'bug-step__danger' : 'btn--primary'"
        :disabled="saving"
      >
        {{ saving ? 'Saving…' : meta.label }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.bug-step__description {
  margin-bottom: var(--space-4);
  color: var(--color-text-secondary);
}

.bug-step__danger {
  border-color: var(--tone-red-fg);
  background: var(--tone-red-fg);
  color: #fff;
}

.bug-step__danger:hover:not(:disabled) {
  filter: brightness(0.92);
}
</style>
