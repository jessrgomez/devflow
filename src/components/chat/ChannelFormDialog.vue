<script setup>
/*
 * Create a channel in the current project. The name is turned into a channel
 * name while typing ("Release Notes" -> release-notes). `submit` is an async
 * function from the parent that saves and throws on failure.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import FormField from '@/components/base/FormField.vue'
import {
  CHANNEL_DESCRIPTION_MAX,
  CHANNEL_NAME_MAX,
  normalizeChannelName,
  toChannelPayload,
  validateChannelForm,
} from '@/utils/channelValidation.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  projectName: { type: String, required: true },
  /** Names already used in the project. */
  existingNames: { type: Array, default: () => [] },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const FIELD_ELEMENT_IDS = { name: 'channel-name', description: 'channel-description' }

const form = reactive({ name: '', description: '' })
const errors = ref({})
const submitted = ref(false)
const saving = ref(false)
const saveError = ref('')

const isDirty = computed(() => Boolean(form.name || form.description))

watch(
  () => props.open,
  (open) => {
    if (!open) return
    Object.assign(form, { name: '', description: '' })
    errors.value = {}
    submitted.value = false
    saveError.value = ''
  },
  { immediate: true },
)

const validate = () => validateChannelForm(form, { existingNames: props.existingNames })

watch(
  form,
  () => {
    if (submitted.value) errors.value = validate()
  },
  { deep: true },
)

function handleNameInput(event) {
  form.name = normalizeChannelName(event.target.value)
  // Keep the field showing the normalized value even when the model didn't change.
  event.target.value = form.name
}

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
    await props.submit(toChannelPayload(form))
    Object.assign(form, { name: '', description: '' })
    emit('close')
  } catch (err) {
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

function confirmClose() {
  if (saving.value) return false
  return !isDirty.value || window.confirm('Discard this new channel?')
}

function cancel() {
  if (confirmClose()) emit('close')
}
</script>

<template>
  <BaseDialog :open="open" title="New channel" :before-close="confirmClose" @close="emit('close')">
    <form id="channel-form" novalidate @submit.prevent="handleSubmit">
      <p class="channel-form__intro">Everyone on {{ projectName }} can read and post in it.</p>
      <p class="form-required-note">Fields marked <span aria-hidden="true">*</span> are required.</p>

      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <fieldset class="form-fieldset" :disabled="saving">
        <div class="form-grid">
          <FormField
            id="channel-name"
            label="Name"
            :hint="`Lowercase letters, numbers and hyphens. ${form.name.length} / ${CHANNEL_NAME_MAX} characters`"
            :error="errors.name"
            required
          >
            <template #default="{ describedBy, invalid }">
              <div class="channel-name">
                <AppIcon name="hash" :size="16" class="channel-name__hash" />
                <input
                  id="channel-name"
                  :value="form.name"
                  class="form-control"
                  type="text"
                  autocomplete="off"
                  autofocus
                  placeholder="release-notes"
                  :maxlength="CHANNEL_NAME_MAX"
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                  aria-required="true"
                  @input="handleNameInput"
                />
              </div>
            </template>
          </FormField>

          <FormField
            id="channel-description"
            label="Description"
            :hint="`What is it for? ${form.description.length} / ${CHANNEL_DESCRIPTION_MAX} characters`"
            :error="errors.description"
          >
            <template #default="{ describedBy, invalid }">
              <input
                id="channel-description"
                v-model="form.description"
                class="form-control"
                type="text"
                autocomplete="off"
                placeholder="e.g. What shipped and when"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>
        </div>
      </fieldset>
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="cancel">Cancel</button>
      <button type="submit" form="channel-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Creating…' : 'Create channel' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.channel-form__intro {
  margin-bottom: var(--space-2);
  color: var(--color-text-secondary);
}

.channel-name {
  position: relative;
}

.channel-name__hash {
  position: absolute;
  top: 50%;
  left: 12px;
  color: var(--color-text-muted);
  transform: translateY(-50%);
  pointer-events: none;
}

.channel-name .form-control {
  padding-left: 34px;
}
</style>
