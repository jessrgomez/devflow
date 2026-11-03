<script setup>
/*
 * Create or edit a release: version, name, target date and notes. Validation
 * runs on submit, then live while fixing. `submit` saves and throws on failure.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import FormField from '@/components/base/FormField.vue'
import {
  RELEASE_DESCRIPTION_MAX,
  RELEASE_NAME_MAX,
  RELEASE_VERSION_MAX,
  toReleasePayload,
  validateReleaseForm,
} from '@/utils/releaseValidation.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  /** Set to edit; null to create. */
  release: { type: Object, default: null },
  projectName: { type: String, required: true },
  /** Every version in the project (for the duplicate check). */
  versions: { type: Array, default: () => [] },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const FIELD_ELEMENT_IDS = {
  version: 'release-version',
  name: 'release-name',
  targetDate: 'release-target-date',
  description: 'release-description',
}

const isEdit = computed(() => Boolean(props.release))
const form = reactive({ version: '', name: '', targetDate: '', description: '' })
const errors = ref({})
const submitted = ref(false)
const saving = ref(false)
const saveError = ref('')
const initialSnapshot = ref('')
const isDirty = computed(() => JSON.stringify(form) !== initialSnapshot.value)

watch(
  () => props.open,
  (open) => {
    if (!open) return
    const release = props.release
    Object.assign(form, {
      version: release?.version ?? '',
      name: release?.name ?? '',
      targetDate: release?.targetDate ?? '',
      description: release?.description ?? '',
    })
    initialSnapshot.value = JSON.stringify(form)
    errors.value = {}
    submitted.value = false
    saveError.value = ''
  },
  { immediate: true },
)

const validate = () =>
  validateReleaseForm(form, {
    otherVersions: props.versions.filter((version) => version !== props.release?.version),
  })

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
    await props.submit(toReleasePayload(form))
    initialSnapshot.value = JSON.stringify(form)
    emit('close')
  } catch (err) {
    errors.value = err?.errors ?? {}
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

const confirmDiscard = useDiscardConfirm()

async function confirmClose() {
  if (saving.value) return false
  return !isDirty.value || (await confirmDiscard(isEdit.value ? 'Discard your changes?' : 'Discard this new release?'))
}

async function cancel() {
  if (await confirmClose()) emit('close')
}
</script>

<template>
  <BaseDialog
    :open="open"
    :title="isEdit ? `Edit release ${release.version}` : 'New release'"
    :before-close="confirmClose"
    @close="emit('close')"
  >
    <form id="release-form" novalidate @submit.prevent="handleSubmit">
      <p class="release-form__intro">
        A version of {{ projectName }} that tasks are planned into. It ships when a production deployment succeeds.
      </p>
      <p class="form-required-note">Fields marked <span aria-hidden="true">*</span> are required.</p>

      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <fieldset class="form-fieldset" :disabled="saving">
        <div class="form-grid">
          <FormField
            id="release-version"
            label="Version"
            :hint="`Like 2.14.0, the same as your Git tag. Up to ${RELEASE_VERSION_MAX} characters.`"
            :error="errors.version"
            required
          >
            <template #default="{ describedBy, invalid }">
              <input
                id="release-version"
                v-model="form.version"
                class="form-control"
                type="text"
                autocomplete="off"
                spellcheck="false"
                placeholder="2.15.0"
                :maxlength="RELEASE_VERSION_MAX"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                aria-required="true"
              />
            </template>
          </FormField>

          <FormField id="release-target-date" label="Target date" :error="errors.targetDate">
            <template #default="{ describedBy, invalid }">
              <input
                id="release-target-date"
                v-model="form.targetDate"
                class="form-control"
                type="date"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField
            id="release-name"
            label="Name"
            :hint="`Optional, e.g. the headline feature. ${form.name.length} / ${RELEASE_NAME_MAX}`"
            :error="errors.name"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <input
                id="release-name"
                v-model="form.name"
                class="form-control"
                type="text"
                autocomplete="off"
                placeholder="Invoice exports"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField
            id="release-description"
            label="Notes"
            :hint="`Shown at the top of the release notes. ${form.description.length} / ${RELEASE_DESCRIPTION_MAX}`"
            :error="errors.description"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <textarea
                id="release-description"
                v-model="form.description"
                class="form-control"
                rows="3"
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
      <button type="submit" form="release-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Saving…' : isEdit ? 'Save changes' : 'Create release' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.release-form__intro {
  margin-bottom: var(--space-2);
  color: var(--color-text-secondary);
}
</style>
