<script setup>
/*
 * Create or edit a project. Validation runs on submit, then live while the
 * user fixes errors. The parent passes `submit`, an async function that saves
 * and throws on failure; the error is shown at the top of the form.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import FormField from '@/components/base/FormField.vue'
import {
  PROJECT_COLORS,
  PROJECT_DESCRIPTION_MAX,
  suggestProjectKey,
  toProjectPayload,
  validateProjectForm,
} from '@/utils/projectValidation.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  /** Set to edit an existing project; null to create one. */
  project: { type: Object, default: null },
  existingProjects: { type: Array, default: () => [] },
  users: { type: Array, default: () => [] },
  currentUserId: { type: String, default: null },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

// Used to focus the first field with an error after a failed submit.
const FIELD_ELEMENT_IDS = {
  name: 'project-name',
  key: 'project-key',
  color: 'project-color-0',
  description: 'project-description',
  memberIds: 'project-members-first',
}

const isEdit = computed(() => Boolean(props.project))
const form = reactive({ name: '', key: '', description: '', color: '', memberIds: [] })
const errors = ref({})
const submitted = ref(false)
const saving = ref(false)
const saveError = ref('')
const keyEditedByUser = ref(false)
const initialSnapshot = ref('')

const isDirty = computed(() => JSON.stringify(form) !== initialSnapshot.value)

function resetForm() {
  const project = props.project
  Object.assign(form, {
    name: project?.name ?? '',
    key: project?.key ?? '',
    description: project?.description ?? '',
    color: project?.color ?? PROJECT_COLORS[0].value,
    memberIds: project ? [...project.memberIds] : [props.currentUserId].filter(Boolean),
  })
  errors.value = {}
  submitted.value = false
  saveError.value = ''
  keyEditedByUser.value = false
  initialSnapshot.value = JSON.stringify(form)
}

watch(
  () => props.open,
  (open) => {
    if (open) resetForm()
  },
  { immediate: true },
)

// Suggest a key from the name until the user types their own.
watch(
  () => form.name,
  (name) => {
    if (!isEdit.value && !keyEditedByUser.value) form.key = suggestProjectKey(name)
  },
)

function handleKeyInput(event) {
  keyEditedByUser.value = true
  const cleaned = event.target.value.toUpperCase().replace(/[^A-Z]/g, '').slice(0, 5)
  form.key = cleaned
  event.target.value = cleaned // keep the field in sync when a typed character was removed
}

function validate() {
  return validateProjectForm(form, {
    existingProjects: props.existingProjects,
    editingProjectId: props.project?.id ?? null,
  })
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

  const firstInvalidField = Object.keys(FIELD_ELEMENT_IDS).find((field) => errors.value[field])
  if (firstInvalidField) {
    await nextTick()
    document.getElementById(FIELD_ELEMENT_IDS[firstInvalidField])?.focus()
    return
  }

  saving.value = true
  saveError.value = ''
  try {
    await props.submit(toProjectPayload(form))
    initialSnapshot.value = JSON.stringify(form)
    emit('close')
  } catch (err) {
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

const confirmDiscard = useDiscardConfirm()

async function confirmClose() {
  if (saving.value) return false
  return !isDirty.value || (await confirmDiscard('Discard your changes to this project?'))
}

async function cancel() {
  if (await confirmClose()) emit('close')
}
</script>

<template>
  <BaseDialog
    :open="open"
    :title="isEdit ? `Edit ${project.name}` : 'New project'"
    size="lg"
    :before-close="confirmClose"
    @close="emit('close')"
  >
    <form id="project-form" novalidate @submit.prevent="handleSubmit">
      <p class="form-required-note">Fields marked <span aria-hidden="true">*</span> are required.</p>

      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <fieldset class="form-fieldset" :disabled="saving">
        <div class="form-grid form-grid--2">
          <FormField id="project-name" label="Project name" :error="errors.name" required class="form-grid__full">
            <template #default="{ describedBy, invalid }">
              <input
                id="project-name"
                v-model="form.name"
                class="form-control"
                type="text"
                autocomplete="off"
                autofocus
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                aria-required="true"
              />
            </template>
          </FormField>

          <FormField
            id="project-key"
            label="Key"
            :hint="
              isEdit
                ? 'The key can’t change because every task ID is built from it.'
                : `Used in task IDs, like ${form.key || 'WEB'}-1.`
            "
            :error="errors.key"
            :required="!isEdit"
          >
            <template #default="{ describedBy, invalid }">
              <input
                id="project-key"
                :value="form.key"
                class="form-control project-form__key"
                type="text"
                maxlength="5"
                autocomplete="off"
                autocapitalize="characters"
                spellcheck="false"
                :disabled="isEdit"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                :aria-required="!isEdit"
                @input="handleKeyInput"
              />
            </template>
          </FormField>

          <fieldset class="form-fieldset" :aria-describedby="errors.color ? 'project-color-error' : undefined">
            <legend class="field-legend">
              Color<span class="field-legend__required" aria-hidden="true">*</span>
            </legend>
            <div class="swatches">
              <label
                v-for="(color, index) in PROJECT_COLORS"
                :key="color.value"
                class="swatch"
                :title="color.label"
              >
                <input
                  :id="`project-color-${index}`"
                  v-model="form.color"
                  class="swatch__input"
                  type="radio"
                  name="project-color"
                  :value="color.value"
                />
                <span class="swatch__dot" :style="{ backgroundColor: color.value }">
                  <AppIcon v-if="form.color === color.value" name="check" :size="14" :stroke-width="3" />
                </span>
                <span class="visually-hidden">{{ color.label }}</span>
              </label>
            </div>
            <p v-if="errors.color" id="project-color-error" class="field-error-text">{{ errors.color }}</p>
          </fieldset>

          <FormField
            id="project-description"
            label="Description"
            :hint="`${form.description.length} / ${PROJECT_DESCRIPTION_MAX} characters`"
            :error="errors.description"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <textarea
                id="project-description"
                v-model="form.description"
                class="form-control"
                rows="3"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <fieldset
            class="form-fieldset form-grid__full"
            :aria-describedby="errors.memberIds ? 'project-members-error' : undefined"
          >
            <legend class="field-legend">
              Team members<span class="field-legend__required" aria-hidden="true">*</span>
            </legend>
            <ul role="list" class="member-options">
              <li v-for="(user, index) in users" :key="user.id">
                <label class="member-option">
                  <input
                    :id="index === 0 ? 'project-members-first' : undefined"
                    v-model="form.memberIds"
                    type="checkbox"
                    :value="user.id"
                  />
                  <BaseAvatar :user="user" :size="28" decorative />
                  <span class="member-option__text">
                    <span class="member-option__name">
                      {{ user.name }}<template v-if="user.id === currentUserId"> (you)</template>
                    </span>
                    <span class="member-option__title">{{ user.title }}</span>
                  </span>
                </label>
              </li>
            </ul>
            <p v-if="errors.memberIds" id="project-members-error" class="field-error-text">
              {{ errors.memberIds }}
            </p>
          </fieldset>
        </div>
      </fieldset>
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="cancel">Cancel</button>
      <button type="submit" form="project-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Saving…' : isEdit ? 'Save changes' : 'Create project' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.project-form__key {
  font-family: var(--font-mono);
  letter-spacing: 0.06em;
  text-transform: uppercase;
}

/* ---------- Color swatches ---------- */
.swatches {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  padding-top: 2px;
}

.swatch {
  position: relative;
  cursor: pointer;
}

.swatch__input {
  position: absolute;
  opacity: 0;
}

.swatch__dot {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border-radius: var(--radius-md);
  color: #fff;
  transition: transform var(--duration-fast) ease;
}

.swatch:hover .swatch__dot {
  transform: scale(1.08);
}

.swatch__input:focus-visible + .swatch__dot {
  outline: 2px solid var(--color-focus-ring);
  outline-offset: 2px;
}

.swatch__input:disabled + .swatch__dot {
  opacity: 0.5;
}

/* ---------- Member checkboxes ---------- */
.member-options {
  display: grid;
  gap: var(--space-1);
  margin: 0;
  padding: var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

@media (min-width: 560px) {
  .member-options {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

.member-option {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2);
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.member-option:hover {
  background: var(--color-bg-hover);
}

.member-option__text {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.3;
}

.member-option__name {
  color: var(--color-text);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.member-option__title {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}
</style>
