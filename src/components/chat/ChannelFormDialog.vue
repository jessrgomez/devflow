<script setup>
/*
 * Create a channel in the current project. The name is turned into a channel
 * name while typing ("Release Notes" -> release-notes). `submit` is an async
 * function from the parent that saves and throws on failure.
 *
 * Public: everyone on the project. Private: only the people chosen here (you're always in it);
 * nobody else sees it, admins included.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import FormField from '@/components/base/FormField.vue'
import MemberChecklist from '@/components/base/MemberChecklist.vue'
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
  /** The project's members (users), who can be added to a private channel. */
  members: { type: Array, default: () => [] },
  currentUserId: { type: String, default: null },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const FIELD_ELEMENT_IDS = { name: 'channel-name', description: 'channel-description', memberIds: 'channel-members-first' }

const emptyForm = () => ({ name: '', description: '', isPrivate: false, memberIds: [props.currentUserId].filter(Boolean) })
const form = reactive(emptyForm())
const errors = ref({})
const submitted = ref(false)
const saving = ref(false)
const saveError = ref('')

const isDirty = computed(() => Boolean(form.name || form.description || form.isPrivate))

watch(
  () => props.open,
  (open) => {
    if (!open) return
    Object.assign(form, emptyForm())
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
    Object.assign(form, emptyForm())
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
  return !isDirty.value || (await confirmDiscard('Discard this new channel?'))
}

async function cancel() {
  if (await confirmClose()) emit('close')
}
</script>

<template>
  <BaseDialog :open="open" title="New channel" :before-close="confirmClose" @close="emit('close')">
    <form id="channel-form" novalidate @submit.prevent="handleSubmit">
      <p class="channel-form__intro">
        <template v-if="form.isPrivate">Only the people you choose can see it, read it and post in it.</template>
        <template v-else>Everyone on {{ projectName }} can read and post in it.</template>
      </p>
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

          <fieldset class="form-fieldset form-grid__full">
            <legend class="field-legend">Who can see it</legend>
            <div class="channel-visibility">
              <label class="channel-visibility__option">
                <input v-model="form.isPrivate" type="radio" name="channel-visibility" :value="false" />
                <AppIcon name="hash" :size="16" />
                <span><strong>Public</strong> Everyone on the project</span>
              </label>
              <label class="channel-visibility__option">
                <input v-model="form.isPrivate" type="radio" name="channel-visibility" :value="true" />
                <AppIcon name="lock" :size="16" />
                <span><strong>Private</strong> Only the people you choose</span>
              </label>
            </div>
          </fieldset>

          <fieldset v-if="form.isPrivate" class="form-fieldset form-grid__full">
            <legend class="field-legend">Members</legend>
            <MemberChecklist
              v-model="form.memberIds"
              :users="members"
              :current-user-id="currentUserId"
              :locked-ids="[currentUserId]"
              first-id="channel-members-first"
            />
            <p class="channel-form__hint">You're always in channels you create. Members can add people or leave later.</p>
          </fieldset>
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

.channel-form__hint {
  margin-top: var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.channel-visibility {
  display: grid;
  gap: var(--space-2);
}

@media (min-width: 560px) {
  .channel-visibility {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

.channel-visibility__option {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  cursor: pointer;
}

.channel-visibility__option:has(input:checked) {
  border-color: var(--color-primary-600);
  background: var(--color-bg-subtle);
}

.channel-visibility__option strong {
  display: block;
  color: var(--color-text);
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
