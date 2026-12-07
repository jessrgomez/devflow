<script setup>
/*
 * The review's decision on one bug: what was concluded, the discussion, follow-up notes and what it
 * proposes for the bug (severity, priority, developer, target date; "No change" leaves it). Saving
 * records a proposal only: the bug changes when someone who may triage bugs approves it and it's
 * applied. Rejecting needs "Triage bugs". `submit` saves and throws on failure.
 */
import { onMounted, reactive, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import FormField from '@/components/base/FormField.vue'
import { BUG_SEVERITIES } from '@/constants/bugMeta.js'
import { BUG_REVIEW_DECISIONS, DECISION_DISCUSSION_MAX, DECISION_FOLLOW_UP_MAX } from '@/constants/meetingTypes.js'
import { TASK_PRIORITIES } from '@/constants/taskMeta.js'

const props = defineProps({
  bug: { type: Object, required: true },
  members: { type: Array, default: () => [] },
  /** bugs.triage: may reject. */
  canReject: { type: Boolean, default: false },
  submit: { type: Function, required: true },
})
const emit = defineEmits(['cancel'])

const form = reactive({})
const errors = ref({})
const saving = ref(false)
const saveError = ref('')
const fieldId = (name) => `decision-${props.bug.taskId}-${name}`

// Filled once when it opens: live refreshes while you edit never reset it (saving what changed
// meanwhile is refused with a 409, If-Match).
const decision = props.bug.decision
Object.assign(form, {
  decision: decision?.decision ?? '',
  discussion: decision?.discussion ?? '',
  followUp: decision?.followUp ?? '',
  proposedSeverity: decision?.proposedSeverity ?? '',
  proposedPriority: decision?.proposedPriority ?? '',
  proposedAssigneeId: decision?.proposedAssigneeId ?? '',
  targetDate: decision?.targetDate ?? '',
})
onMounted(() => document.getElementById(fieldId('decision'))?.focus())

async function save() {
  errors.value = {}
  saveError.value = ''
  if (!form.decision) {
    errors.value = { decision: 'Choose the review’s decision.' }
    document.getElementById(fieldId('decision'))?.focus()
    return
  }
  saving.value = true
  try {
    await props.submit({
      decision: form.decision,
      discussion: form.discussion.trim(),
      followUp: form.followUp.trim(),
      proposedSeverity: form.proposedSeverity || null,
      proposedPriority: form.proposedPriority || null,
      proposedAssigneeId: form.proposedAssigneeId || null,
      targetDate: form.targetDate || null,
    })
  } catch (err) {
    errors.value = err?.errors ?? {}
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <form class="decision-form" novalidate :aria-label="`Decision on ${bug.key}`" @submit.prevent="save">
    <div v-if="saveError" class="form-alert" role="alert">
      <AppIcon name="alert" :size="16" />
      <span>{{ saveError }}</span>
    </div>
    <fieldset class="form-fieldset decision-form__fields" :disabled="saving">
      <FormField :id="fieldId('decision')" label="Decision" :error="errors.decision" required class="decision-form__wide">
        <template #default="{ describedBy, invalid }">
          <select
            :id="fieldId('decision')"
            v-model="form.decision"
            class="form-control"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
            aria-required="true"
          >
            <option value="" disabled>Choose a decision</option>
            <option
              v-for="option in BUG_REVIEW_DECISIONS"
              :key="option.key"
              :value="option.key"
              :disabled="option.needsTriage && !canReject"
            >
              {{ option.label }}{{ option.needsTriage && !canReject ? ' (needs “Triage bugs”)' : '' }}
            </option>
          </select>
        </template>
      </FormField>
      <FormField
        :id="fieldId('discussion')"
        label="Discussion summary"
        :hint="`Optional. ${form.discussion.length} / ${DECISION_DISCUSSION_MAX}`"
        :error="errors.discussion"
        class="decision-form__wide"
      >
        <template #default="{ describedBy, invalid }">
          <textarea
            :id="fieldId('discussion')"
            v-model="form.discussion"
            class="form-control"
            rows="2"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          />
        </template>
      </FormField>
      <FormField :id="fieldId('severity')" label="Proposed severity" :error="errors.proposedSeverity">
        <template #default="{ describedBy, invalid }">
          <select :id="fieldId('severity')" v-model="form.proposedSeverity" class="form-control" :aria-describedby="describedBy" :aria-invalid="invalid">
            <option value="">No change</option>
            <option v-for="option in BUG_SEVERITIES" :key="option.key" :value="option.key">{{ option.label }}</option>
          </select>
        </template>
      </FormField>
      <FormField :id="fieldId('priority')" label="Proposed priority" :error="errors.proposedPriority">
        <template #default="{ describedBy, invalid }">
          <select :id="fieldId('priority')" v-model="form.proposedPriority" class="form-control" :aria-describedby="describedBy" :aria-invalid="invalid">
            <option value="">No change</option>
            <option v-for="option in TASK_PRIORITIES" :key="option.key" :value="option.key">{{ option.label }}</option>
          </select>
        </template>
      </FormField>
      <FormField :id="fieldId('assignee')" label="Responsible developer" :error="errors.proposedAssigneeId">
        <template #default="{ describedBy, invalid }">
          <select
            :id="fieldId('assignee')"
            v-model="form.proposedAssigneeId"
            class="form-control"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          >
            <option value="">No change</option>
            <option v-for="member in members" :key="member.id" :value="member.id">{{ member.name }}</option>
          </select>
        </template>
      </FormField>
      <FormField :id="fieldId('target')" label="Target resolution date" hint="Optional. Kept on the decision." :error="errors.targetDate">
        <template #default="{ describedBy, invalid }">
          <input
            :id="fieldId('target')"
            v-model="form.targetDate"
            class="form-control"
            type="date"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          />
        </template>
      </FormField>
      <FormField
        :id="fieldId('follow-up')"
        label="Follow-up notes"
        :hint="`Optional. ${form.followUp.length} / ${DECISION_FOLLOW_UP_MAX}`"
        :error="errors.followUp"
        class="decision-form__wide"
      >
        <template #default="{ describedBy, invalid }">
          <textarea
            :id="fieldId('follow-up')"
            v-model="form.followUp"
            class="form-control"
            rows="2"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          />
        </template>
      </FormField>
    </fieldset>
    <p class="decision-form__note">This records the decision. {{ bug.key }} only changes once it’s approved and applied.</p>
    <div class="decision-form__actions">
      <button type="button" class="btn btn--ghost btn--sm" :disabled="saving" @click="emit('cancel')">Cancel</button>
      <button type="submit" class="btn btn--primary btn--sm" :disabled="saving">
        {{ saving ? 'Saving…' : 'Save decision' }}
      </button>
    </div>
  </form>
</template>

<style scoped>
.decision-form {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
}

.decision-form__fields {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  gap: var(--space-3);
}

.decision-form__wide {
  grid-column: 1 / -1;
}

.decision-form__note {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.decision-form__actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
}
</style>
