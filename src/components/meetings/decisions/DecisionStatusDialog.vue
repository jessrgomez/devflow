<script setup>
/*
 * Change a decision's status: active again, superseded (by the decision that replaced it) or reversed
 * (with the reason). Decisions are never deleted; withdrawn is the minutes' own (a decision removed in
 * a revision) and isn't offered. The API checks everything again.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import FormField from '@/components/base/FormField.vue'
import {
  DECISION_LIMITS,
  decisionOptionLabel,
  replacementOptions,
  statusChoices,
  toStatusPayload,
  validateStatusChange,
} from '@/utils/decisions.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  decision: { type: Object, default: null },
  /** The project's decisions (for "Replaced by"). */
  decisions: { type: Array, default: () => [] },
  /** Called with the request body; throws on failure (the dialog shows the error). */
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const HINTS = {
  active: 'The decision holds (again).',
  superseded: 'A newer decision replaced it.',
  reversed: 'The team went back on it. Say why, so nobody repeats the discussion.',
}

const form = reactive({ status: 'superseded', reason: '', supersededById: '' })
const errors = ref({})
const saveError = ref('')
const saving = ref(false)

const choices = computed(() => statusChoices(props.decision))
const replacements = computed(() => replacementOptions(props.decisions, props.decision))

watch(
  () => props.open,
  async (open) => {
    if (!open || !props.decision) return
    const current = props.decision.status
    form.status = current === 'active' ? 'superseded' : current
    form.reason = props.decision.statusReason ?? ''
    form.supersededById = props.decision.supersededBy?.id ?? ''
    errors.value = {}
    saveError.value = ''
    await nextTick()
    document.querySelector('#decision-status-form input[type="radio"]:checked')?.focus()
  },
  { immediate: true },
)

async function handleSubmit() {
  errors.value = validateStatusChange(form, props.decision)
  if (Object.keys(errors.value).length) return
  saving.value = true
  saveError.value = ''
  try {
    await props.submit(toStatusPayload(form))
    emit('close')
  } catch (err) {
    errors.value = err?.errors ?? {}
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <BaseDialog
    :open="open && Boolean(decision)"
    :title="decision ? `Status of decision #${decision.number}` : 'Status'"
    size="md"
    @close="emit('close')"
  >
    <form v-if="decision" id="decision-status-form" novalidate @submit.prevent="handleSubmit">
      <p class="decision-status__title">{{ decision.title }}</p>

      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <fieldset class="decision-status__choices">
        <legend class="decision-status__label">Status</legend>
        <label v-for="choice in choices" :key="choice.value" class="decision-status__choice">
          <input v-model="form.status" type="radio" name="decision-status" :value="choice.value" />
          <span>
            <strong>{{ choice.label }}</strong>
            <span class="decision-status__hint">{{ HINTS[choice.value] }}</span>
          </span>
        </label>
        <p v-if="errors.status" class="decision-status__error" role="alert">{{ errors.status }}</p>
      </fieldset>

      <FormField
        v-if="form.status === 'superseded'"
        id="decision-replaced-by"
        label="Replaced by"
        :hint="replacements.length ? '' : 'Record the newer decision first, then choose it here.'"
        :error="errors.supersededById"
        required
      >
        <template #default="{ describedBy, invalid }">
          <select
            id="decision-replaced-by"
            v-model="form.supersededById"
            class="form-control"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          >
            <option value="">Choose a decision</option>
            <option v-for="option in replacements" :key="option.id" :value="option.id">
              {{ decisionOptionLabel(option) }}
            </option>
          </select>
        </template>
      </FormField>

      <FormField
        v-if="form.status !== 'active'"
        id="decision-reason"
        :label="form.status === 'reversed' ? 'Why it was reversed' : 'Note (optional)'"
        :error="errors.reason"
        :required="form.status === 'reversed'"
      >
        <template #default="{ describedBy, invalid }">
          <textarea
            id="decision-reason"
            v-model="form.reason"
            class="form-control"
            rows="3"
            :maxlength="DECISION_LIMITS.reason"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          />
        </template>
      </FormField>
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="emit('close')">Cancel</button>
      <button type="submit" form="decision-status-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Saving…' : 'Change status' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
#decision-status-form {
  display: grid;
  gap: var(--space-3);
}

.decision-status__title {
  font-weight: var(--weight-semibold);
  overflow-wrap: anywhere;
  white-space: pre-line;
}

.decision-status__choices {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  border: 0;
}

.decision-status__label {
  padding: 0;
  color: var(--color-gray-800);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.decision-status__choice {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  min-height: 44px;
  padding: var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  cursor: pointer;
}

.decision-status__choice input {
  margin-top: 3px;
}

.decision-status__choice > span {
  display: grid;
  gap: 2px;
}

.decision-status__hint {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.decision-status__error {
  color: var(--tone-red-fg);
  font-size: var(--text-sm);
}
</style>
