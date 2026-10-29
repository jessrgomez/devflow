<script setup>
/* Change your own password. This session stays signed in; every other one is signed out. */
import { nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import FormField from '@/components/base/FormField.vue'
import { useAuthStore } from '@/stores/authStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { PASSWORD_MAX, PASSWORD_MIN, validatePasswordChange } from '@/utils/accountValidation.js'

const props = defineProps({
  open: { type: Boolean, default: false },
})

const emit = defineEmits(['close'])

const auth = useAuthStore()
const toast = useToastStore()

const FIELD_IDS = {
  currentPassword: 'password-current',
  newPassword: 'password-new',
  confirmPassword: 'password-confirm',
}

const form = reactive({ currentPassword: '', newPassword: '', confirmPassword: '' })
const errors = ref({})
const saveError = ref('')
const saving = ref(false)

watch(
  () => props.open,
  (open) => {
    if (!open) return
    Object.assign(form, { currentPassword: '', newPassword: '', confirmPassword: '' })
    errors.value = {}
    saveError.value = ''
  },
)

async function focusFirstError() {
  await nextTick()
  const field = Object.keys(FIELD_IDS).find((name) => errors.value[name])
  if (field) document.getElementById(FIELD_IDS[field])?.focus()
}

async function handleSubmit() {
  saveError.value = ''
  errors.value = validatePasswordChange(form, auth.user?.email)
  if (Object.keys(errors.value).length) {
    await focusFirstError()
    return
  }
  saving.value = true
  try {
    await auth.changePassword(form.currentPassword, form.newPassword)
    toast.success('Password changed. You were signed out on your other devices.')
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
</script>

<template>
  <BaseDialog :open="open" title="Change password" :before-close="() => !saving" @close="emit('close')">
    <form id="change-password-form" novalidate class="password-form" @submit.prevent="handleSubmit">
      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <!-- Lets password managers pair the new password with the right account. -->
      <input type="text" name="username" autocomplete="username" :value="auth.user?.email" hidden readonly />

      <FormField id="password-current" label="Current password" :error="errors.currentPassword" required>
        <template #default="{ describedBy, invalid }">
          <input
            id="password-current"
            v-model="form.currentPassword"
            class="form-control"
            type="password"
            autocomplete="current-password"
            autofocus
            :disabled="saving"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          />
        </template>
      </FormField>

      <FormField
        id="password-new"
        label="New password"
        :hint="`${PASSWORD_MIN} to ${PASSWORD_MAX} characters. A few unrelated words make a strong, memorable password.`"
        :error="errors.newPassword"
        required
      >
        <template #default="{ describedBy, invalid }">
          <input
            id="password-new"
            v-model="form.newPassword"
            class="form-control"
            type="password"
            autocomplete="new-password"
            :disabled="saving"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          />
        </template>
      </FormField>

      <FormField id="password-confirm" label="Repeat new password" :error="errors.confirmPassword" required>
        <template #default="{ describedBy, invalid }">
          <input
            id="password-confirm"
            v-model="form.confirmPassword"
            class="form-control"
            type="password"
            autocomplete="new-password"
            :disabled="saving"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          />
        </template>
      </FormField>
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="emit('close')">Cancel</button>
      <button type="submit" form="change-password-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Saving…' : 'Change password' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.password-form {
  display: grid;
  gap: var(--space-4);
}
</style>
