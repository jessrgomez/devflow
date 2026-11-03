<script setup>
/*
 * Add a person to the workspace. `submit` is an async function from the page
 * that calls the API and throws on failure; server errors are shown here.
 */
import { nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import FormField from '@/components/base/FormField.vue'
import TemporaryPasswordField from './TemporaryPasswordField.vue'
import { ROLES } from '@/constants/roles.js'
import { generateTemporaryPassword, validateNewAccount } from '@/utils/accountValidation.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  existingAccounts: { type: Array, default: () => [] },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const FIELD_IDS = {
  name: 'account-name',
  email: 'account-email',
  title: 'account-title',
  role: 'account-role-member',
  password: 'account-password',
}

const form = reactive({ name: '', email: '', title: '', role: 'member', password: '' })
const errors = ref({})
const submitted = ref(false)
const saving = ref(false)
const saveError = ref('')

watch(
  () => props.open,
  (open) => {
    if (!open) return
    Object.assign(form, { name: '', email: '', title: '', role: 'member', password: generateTemporaryPassword() })
    errors.value = {}
    submitted.value = false
    saveError.value = ''
  },
  { immediate: true },
)

watch(
  form,
  () => {
    if (submitted.value) errors.value = validateNewAccount(form, props.existingAccounts)
  },
  { deep: true },
)

const isDirty = () => Boolean(form.name.trim() || form.email.trim() || form.title.trim())

async function focusFirstError() {
  await nextTick()
  const field = Object.keys(FIELD_IDS).find((name) => errors.value[name])
  if (field) document.getElementById(FIELD_IDS[field])?.focus()
}

async function handleSubmit() {
  submitted.value = true
  errors.value = validateNewAccount(form, props.existingAccounts)
  if (Object.keys(errors.value).length) {
    await focusFirstError()
    return
  }

  saving.value = true
  saveError.value = ''
  try {
    await props.submit({
      name: form.name.trim(),
      email: form.email.trim(),
      title: form.title.trim(),
      role: form.role,
      password: form.password,
    })
    emit('close')
  } catch (err) {
    if (err.status === 400 && Object.keys(err.errors ?? {}).length) {
      errors.value = err.errors
      await focusFirstError()
    } else {
      saveError.value = err.message
    }
  } finally {
    saving.value = false
  }
}

const confirmDiscard = useDiscardConfirm()

async function confirmClose() {
  if (saving.value) return false
  return !isDirty() || (await confirmDiscard('Discard this new person?'))
}

async function cancel() {
  if (await confirmClose()) emit('close')
}
</script>

<template>
  <BaseDialog :open="open" title="Add a person" size="lg" :before-close="confirmClose" @close="emit('close')">
    <form id="account-form" novalidate @submit.prevent="handleSubmit">
      <p class="form-required-note">Fields marked <span aria-hidden="true">*</span> are required.</p>

      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <fieldset class="form-fieldset" :disabled="saving">
        <div class="form-grid form-grid--2">
          <FormField id="account-name" label="Name" :error="errors.name" required>
            <template #default="{ describedBy, invalid }">
              <input
                id="account-name"
                v-model="form.name"
                class="form-control"
                type="text"
                autocomplete="off"
                autofocus
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField id="account-email" label="Email" :error="errors.email" required>
            <template #default="{ describedBy, invalid }">
              <input
                id="account-email"
                v-model="form.email"
                class="form-control"
                type="email"
                autocomplete="off"
                autocapitalize="none"
                spellcheck="false"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField id="account-title" label="Job title" :error="errors.title" class="form-grid__full">
            <template #default="{ describedBy, invalid }">
              <input
                id="account-title"
                v-model="form.title"
                class="form-control"
                type="text"
                placeholder="e.g. QA Engineer"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <fieldset class="form-fieldset form-grid__full" :aria-describedby="errors.role ? 'account-role-error' : undefined">
            <legend class="field-legend">Role<span class="field-legend__required" aria-hidden="true">*</span></legend>
            <div class="role-options">
              <label v-for="role in ROLES" :key="role.key" class="role-option">
                <input :id="`account-role-${role.key}`" v-model="form.role" type="radio" name="account-role" :value="role.key" />
                <span>
                  <span class="role-option__label">{{ role.label }}</span>
                  <span class="role-option__description">{{ role.description }}</span>
                </span>
              </label>
            </div>
            <p v-if="errors.role" id="account-role-error" class="field-error-text">{{ errors.role }}</p>
          </fieldset>

          <TemporaryPasswordField
            id="account-password"
            v-model="form.password"
            :error="errors.password"
            :disabled="saving"
            class="form-grid__full"
          />
        </div>
      </fieldset>
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="cancel">Cancel</button>
      <button type="submit" form="account-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Adding…' : 'Add person' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.role-options {
  display: grid;
  gap: var(--space-2);
}

@media (min-width: 560px) {
  .role-options {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

.role-option {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  cursor: pointer;
}

.role-option:hover {
  background: var(--color-bg-hover);
}

.role-option:has(input:checked) {
  border-color: var(--color-primary-500);
  background: var(--color-primary-50);
}

.role-option input {
  margin-top: 3px;
}

.role-option__label {
  display: block;
  font-weight: var(--weight-semibold);
}

.role-option__description {
  display: block;
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  line-height: 1.4;
}
</style>
