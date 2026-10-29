<script setup>
/* An admin sets a new temporary password for someone. Their open sessions are signed out. */
import { ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import TemporaryPasswordField from './TemporaryPasswordField.vue'
import { generateTemporaryPassword, passwordError } from '@/utils/accountValidation.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  account: { type: Object, default: null },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const password = ref('')
const error = ref('')
const saveError = ref('')
const saving = ref(false)

watch(
  () => props.open,
  (open) => {
    if (!open) return
    password.value = generateTemporaryPassword()
    error.value = ''
    saveError.value = ''
  },
  { immediate: true },
)

async function handleSubmit() {
  error.value = passwordError(password.value, props.account?.email)
  if (error.value) {
    document.getElementById('reset-password')?.focus()
    return
  }
  saving.value = true
  saveError.value = ''
  try {
    await props.submit(password.value)
    emit('close')
  } catch (err) {
    if (err.errors?.password) error.value = err.errors.password
    else saveError.value = err.message
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <BaseDialog
    :open="open"
    :title="account ? `Reset ${account.name}’s password` : 'Reset password'"
    :before-close="() => !saving"
    @close="emit('close')"
  >
    <form id="reset-password-form" novalidate @submit.prevent="handleSubmit">
      <p class="reset-note">
        <AppIcon name="alert" :size="16" />
        They’ll be signed out everywhere and will need this password to sign in again.
      </p>
      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>
      <TemporaryPasswordField id="reset-password" v-model="password" :error="error" :disabled="saving" />
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="emit('close')">Cancel</button>
      <button type="submit" form="reset-password-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Saving…' : 'Set new password' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.reset-note {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
  padding: var(--space-3);
  border-radius: var(--radius-md);
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
  font-size: var(--text-sm);
}
</style>
