<script setup>
/*
 * Create or edit a test case: title, suite, priority, the task it tests,
 * preconditions and numbered steps (each with an expected result).
 * Validation runs on submit, then live while the user fixes errors.
 * `submit` is an async function from the parent that saves and throws on failure.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import FormField from '@/components/base/FormField.vue'
import { TASK_PRIORITIES } from '@/constants/taskMeta.js'
import {
  PRECONDITIONS_MAX,
  STEPS_MAX,
  TEST_CASE_TITLE_MAX,
  toTestCasePayload,
  validateTestCaseForm,
} from '@/utils/testCaseValidation.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  /** Set to edit an existing test case; null to create one. */
  testCase: { type: Object, default: null },
  /** Tasks in the project, offered as "the task this case tests". */
  tasks: { type: Array, default: () => [] },
  /** Existing suite names, suggested while typing. */
  suites: { type: Array, default: () => [] },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const isEdit = computed(() => Boolean(props.testCase))

// Steps get a local id so Vue keeps each input with its step when one is removed.
let stepUid = 0
const newStep = (step = { action: '', expected: '' }) => ({ uid: ++stepUid, action: step.action, expected: step.expected })

const form = reactive({
  title: '',
  suite: '',
  priority: 'medium',
  taskId: '',
  preconditions: '',
  steps: [],
})
const errors = ref({})
const submitted = ref(false)
const saving = ref(false)
const saveError = ref('')
const initialSnapshot = ref('')

const isDirty = computed(() => JSON.stringify(form) !== initialSnapshot.value)
const taskOptions = computed(() =>
  [...props.tasks]
    .sort((a, b) => a.key.localeCompare(b.key, undefined, { numeric: true }))
    .map((task) => ({ value: task.id, label: `${task.key} · ${task.title}` })),
)

function resetForm() {
  const testCase = props.testCase
  Object.assign(form, {
    title: testCase?.title ?? '',
    suite: testCase?.suite ?? '',
    priority: testCase?.priority ?? 'medium',
    taskId: testCase?.taskId ?? '',
    preconditions: testCase?.preconditions ?? '',
    steps: testCase ? testCase.steps.map((step) => newStep(step)) : [newStep()],
  })
  errors.value = {}
  submitted.value = false
  saveError.value = ''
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
  return validateTestCaseForm(form, { allowedTaskIds: props.tasks.map((task) => task.id) })
}

watch(
  form,
  () => {
    if (submitted.value) errors.value = validate()
  },
  { deep: true },
)

// ---------- Steps ----------
const stepFieldId = (index, field) => `test-step-${index}-${field}`

async function addStep() {
  form.steps.push(newStep())
  await nextTick()
  document.getElementById(stepFieldId(form.steps.length - 1, 'action'))?.focus()
}

async function removeStep(index) {
  form.steps.splice(index, 1)
  await nextTick()
  const nextIndex = Math.min(index, form.steps.length - 1)
  document.getElementById(stepFieldId(nextIndex, 'action'))?.focus()
}

// ---------- Submit ----------

/** Element ids in form order, used to focus the first field with an error. */
function fieldIdForError(key) {
  const stepMatch = key.match(/^steps\.(\d+)\.(action|expected)$/)
  if (stepMatch) return stepFieldId(Number(stepMatch[1]), stepMatch[2])
  if (key === 'steps') return 'test-add-step'
  return `test-case-${key}`
}

const FIELD_ORDER = ['title', 'suite', 'priority', 'taskId', 'preconditions']

async function handleSubmit() {
  submitted.value = true
  errors.value = validate()

  const errorKeys = Object.keys(errors.value)
  if (errorKeys.length) {
    const firstKey = FIELD_ORDER.find((key) => errors.value[key]) ?? errorKeys[0]
    await nextTick()
    document.getElementById(fieldIdForError(firstKey))?.focus()
    return
  }

  saving.value = true
  saveError.value = ''
  try {
    await props.submit(toTestCasePayload(form))
    initialSnapshot.value = JSON.stringify(form)
    emit('close')
  } catch (err) {
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

function confirmClose() {
  if (saving.value) return false
  return !isDirty.value || window.confirm('Discard your changes to this test case?')
}

function cancel() {
  if (confirmClose()) emit('close')
}
</script>

<template>
  <BaseDialog
    :open="open"
    :title="isEdit ? `Edit ${testCase.key}` : 'New test case'"
    size="lg"
    :before-close="confirmClose"
    @close="emit('close')"
  >
    <form id="test-case-form" novalidate @submit.prevent="handleSubmit">
      <p class="form-required-note">Fields marked <span aria-hidden="true">*</span> are required.</p>

      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <fieldset class="form-fieldset" :disabled="saving">
        <div class="form-grid form-grid--2">
          <FormField
            id="test-case-title"
            label="Title"
            :hint="`${form.title.trim().length} / ${TEST_CASE_TITLE_MAX} characters`"
            :error="errors.title"
            required
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <input
                id="test-case-title"
                v-model="form.title"
                class="form-control"
                type="text"
                autocomplete="off"
                autofocus
                placeholder="What should work? e.g. Pay with a saved card"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                aria-required="true"
              />
            </template>
          </FormField>

          <FormField
            id="test-case-suite"
            label="Suite"
            hint="Groups related cases. Pick an existing suite or type a new one."
            :error="errors.suite"
            required
          >
            <template #default="{ describedBy, invalid }">
              <input
                id="test-case-suite"
                v-model="form.suite"
                class="form-control"
                type="text"
                list="test-case-suite-options"
                autocomplete="off"
                placeholder="e.g. Checkout"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                aria-required="true"
              />
              <datalist id="test-case-suite-options">
                <option v-for="suite in suites" :key="suite" :value="suite" />
              </datalist>
            </template>
          </FormField>

          <FormField id="test-case-priority" label="Priority" :error="errors.priority" required>
            <template #default="{ describedBy, invalid }">
              <select
                id="test-case-priority"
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
            id="test-case-taskId"
            label="Tests task"
            hint="The story or task this case checks, if any."
            :error="errors.taskId"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <select
                id="test-case-taskId"
                v-model="form.taskId"
                class="form-control"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              >
                <option value="">No linked task</option>
                <option v-for="option in taskOptions" :key="option.value" :value="option.value">
                  {{ option.label }}
                </option>
              </select>
            </template>
          </FormField>

          <FormField
            id="test-case-preconditions"
            label="Preconditions"
            :hint="`Test data, account or environment needed. ${form.preconditions.length} / ${PRECONDITIONS_MAX} characters`"
            :error="errors.preconditions"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <textarea
                id="test-case-preconditions"
                v-model="form.preconditions"
                class="form-control form-control--short"
                rows="2"
                placeholder="e.g. Signed in as a customer with a saved card"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>
        </div>

        <fieldset class="form-fieldset steps-fieldset" aria-describedby="test-steps-help">
          <legend class="field-legend">Steps <span class="field-legend__required" aria-hidden="true">*</span></legend>
          <p id="test-steps-help" class="steps-help">What the tester does, in order, and what should happen.</p>

          <ol class="step-list">
            <li v-for="(step, index) in form.steps" :key="step.uid" class="step">
              <div class="step__header">
                <span class="step__number">Step {{ index + 1 }}</span>
                <button
                  type="button"
                  class="icon-btn step__remove"
                  :aria-label="`Remove step ${index + 1}`"
                  :disabled="form.steps.length === 1"
                  @click="removeStep(index)"
                >
                  <AppIcon name="trash" :size="16" />
                </button>
              </div>
              <div class="form-grid form-grid--2">
                <FormField
                  :id="stepFieldId(index, 'action')"
                  :label="`Action (step ${index + 1})`"
                  :error="errors[`steps.${index}.action`]"
                  required
                >
                  <template #default="{ describedBy, invalid }">
                    <textarea
                      :id="stepFieldId(index, 'action')"
                      v-model="step.action"
                      class="form-control form-control--short"
                      rows="2"
                      placeholder="e.g. Select the saved card"
                      :aria-describedby="describedBy"
                      :aria-invalid="invalid"
                      aria-required="true"
                    />
                  </template>
                </FormField>
                <FormField
                  :id="stepFieldId(index, 'expected')"
                  :label="`Expected result (step ${index + 1})`"
                  :error="errors[`steps.${index}.expected`]"
                  required
                >
                  <template #default="{ describedBy, invalid }">
                    <textarea
                      :id="stepFieldId(index, 'expected')"
                      v-model="step.expected"
                      class="form-control form-control--short"
                      rows="2"
                      placeholder="e.g. Only the CVC field is requested"
                      :aria-describedby="describedBy"
                      :aria-invalid="invalid"
                      aria-required="true"
                    />
                  </template>
                </FormField>
              </div>
            </li>
          </ol>

          <p v-if="errors.steps" class="field-error-text">
            <AppIcon name="alert" :size="14" />
            {{ errors.steps }}
          </p>

          <button
            id="test-add-step"
            type="button"
            class="btn btn--secondary btn--sm"
            :disabled="form.steps.length >= STEPS_MAX"
            @click="addStep"
          >
            <AppIcon name="plus" :size="14" />
            Add step
          </button>
        </fieldset>
      </fieldset>
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="cancel">Cancel</button>
      <button type="submit" form="test-case-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Saving…' : isEdit ? 'Save changes' : 'Create test case' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.form-control--short {
  min-height: 64px;
}

.steps-fieldset {
  margin-top: var(--space-5);
  padding-top: var(--space-4);
  border-top: 1px solid var(--color-border);
}

.steps-help {
  margin-bottom: var(--space-3);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.step-list {
  display: grid;
  gap: var(--space-3);
  margin: 0 0 var(--space-3);
  padding: 0;
  list-style: none;
}

.step {
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.step__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: -4px 0 var(--space-2);
}

.step__number {
  color: var(--color-gray-700);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.step__remove {
  width: 32px;
  height: 32px;
}

.step__remove:disabled {
  opacity: 0.4;
}

.step__remove:disabled:hover {
  background: transparent;
}

.steps-fieldset .field-error-text {
  margin: 0 0 var(--space-3);
}
</style>
