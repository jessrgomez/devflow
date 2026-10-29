<script setup>
/*
 * A temporary password an admin sets for someone: pre-filled with a random one,
 * with buttons to make a new one and to copy it so it can be shared privately.
 */
import { ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import FormField from '@/components/base/FormField.vue'
import { PASSWORD_MAX, PASSWORD_MIN, generateTemporaryPassword } from '@/utils/accountValidation.js'

const model = defineModel({ type: String, required: true })

defineProps({
  id: { type: String, required: true },
  error: { type: String, default: '' },
  disabled: { type: Boolean, default: false },
})

const copyStatus = ref('')

function regenerate() {
  model.value = generateTemporaryPassword()
  copyStatus.value = ''
}

async function copy() {
  try {
    await navigator.clipboard.writeText(model.value)
    copyStatus.value = 'Copied.'
  } catch {
    copyStatus.value = 'Copying isn’t allowed here. Select the password and copy it yourself.'
  }
}
</script>

<template>
  <FormField
    :id="id"
    label="Temporary password"
    :hint="`${PASSWORD_MIN} to ${PASSWORD_MAX} characters. Share it privately; they can change it after signing in.`"
    :error="error"
    required
  >
    <template #default="{ describedBy, invalid }">
      <div class="temp-password">
        <input
          :id="id"
          v-model="model"
          class="form-control temp-password__input"
          type="text"
          autocomplete="new-password"
          spellcheck="false"
          :disabled="disabled"
          :aria-describedby="describedBy"
          :aria-invalid="invalid"
        />
        <button type="button" class="btn btn--secondary btn--sm" :disabled="disabled" @click="regenerate">
          <AppIcon name="refresh" :size="14" />
          New
        </button>
        <button type="button" class="btn btn--secondary btn--sm" :disabled="disabled || !model" @click="copy">
          Copy
        </button>
      </div>
      <p class="temp-password__status" aria-live="polite">{{ copyStatus }}</p>
    </template>
  </FormField>
</template>

<style scoped>
.temp-password {
  display: flex;
  gap: var(--space-2);
}

.temp-password__input {
  flex: 1;
  min-width: 0;
  font-family: var(--font-mono);
}

.temp-password .btn {
  flex-shrink: 0;
  min-height: 38px;
}

.temp-password__status {
  min-height: 1em;
  color: var(--tone-teal-fg);
  font-size: var(--text-xs);
}
</style>
