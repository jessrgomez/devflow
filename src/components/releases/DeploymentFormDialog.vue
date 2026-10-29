<script setup>
/*
 * Record a deployment by hand (CI can report them itself, see backend/README.md).
 * A successful production deployment ships the release, so the dialog says so.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import FormField from '@/components/base/FormField.vue'
import { DEPLOYMENT_STATUSES, ENVIRONMENTS } from '@/constants/releaseMeta.js'
import { DEPLOYMENT_NOTES_MAX, toDeploymentPayload, validateDeploymentForm } from '@/utils/releaseValidation.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  /** The release's label, e.g. "v2.14.0". */
  releaseLabel: { type: String, required: true },
  released: { type: Boolean, default: false },
  /** Pre-selected environment ("Mark as released" opens it on production). */
  defaultEnvironment: { type: String, default: 'staging' },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const FIELD_ELEMENT_IDS = { commitSha: 'deploy-commit', url: 'deploy-url', notes: 'deploy-notes' }

const form = reactive({ environment: 'staging', status: 'succeeded', commitSha: '', url: '', notes: '' })
const errors = ref({})
const submitted = ref(false)
const saving = ref(false)
const saveError = ref('')

const shipsRelease = computed(
  () => !props.released && form.environment === 'production' && form.status === 'succeeded',
)

watch(
  () => props.open,
  (open) => {
    if (!open) return
    Object.assign(form, { environment: props.defaultEnvironment, status: 'succeeded', commitSha: '', url: '', notes: '' })
    errors.value = {}
    submitted.value = false
    saveError.value = ''
  },
  { immediate: true },
)

watch(
  form,
  () => {
    if (submitted.value) errors.value = validateDeploymentForm(form)
  },
  { deep: true },
)

async function handleSubmit() {
  submitted.value = true
  errors.value = validateDeploymentForm(form)
  const firstInvalidField = Object.keys(FIELD_ELEMENT_IDS).find((field) => errors.value[field])
  if (firstInvalidField) {
    await nextTick()
    document.getElementById(FIELD_ELEMENT_IDS[firstInvalidField])?.focus()
    return
  }

  saving.value = true
  saveError.value = ''
  try {
    await props.submit(toDeploymentPayload(form))
    emit('close')
  } catch (err) {
    errors.value = err?.errors ?? {}
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

function confirmClose() {
  return !saving.value
}
</script>

<template>
  <BaseDialog :open="open" :title="`Record a deployment of ${releaseLabel}`" :before-close="confirmClose" @close="emit('close')">
    <form id="deployment-form" novalidate @submit.prevent="handleSubmit">
      <div v-if="saveError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ saveError }}</span>
      </div>

      <fieldset class="form-fieldset" :disabled="saving">
        <div class="form-grid">
          <fieldset class="form-fieldset choice">
            <legend class="field-legend">Environment</legend>
            <label v-for="environment in ENVIRONMENTS" :key="environment.key" class="choice__option">
              <input v-model="form.environment" type="radio" name="deploy-environment" :value="environment.key" />
              {{ environment.label }}
            </label>
          </fieldset>

          <fieldset class="form-fieldset choice">
            <legend class="field-legend">Result</legend>
            <label v-for="status in DEPLOYMENT_STATUSES" :key="status.key" class="choice__option">
              <input v-model="form.status" type="radio" name="deploy-status" :value="status.key" />
              {{ status.label }}
            </label>
          </fieldset>

          <FormField id="deploy-commit" label="Commit" hint="Optional: the deployed commit SHA." :error="errors.commitSha">
            <template #default="{ describedBy, invalid }">
              <input
                id="deploy-commit"
                v-model="form.commitSha"
                class="form-control deploy-form__mono"
                type="text"
                autocomplete="off"
                spellcheck="false"
                placeholder="b3c4d5e"
                maxlength="40"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField id="deploy-url" label="Link" hint="Optional: where it's running." :error="errors.url">
            <template #default="{ describedBy, invalid }">
              <input
                id="deploy-url"
                v-model="form.url"
                class="form-control"
                type="url"
                autocomplete="off"
                placeholder="https://"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField
            id="deploy-notes"
            label="Notes"
            :hint="`${form.notes.length} / ${DEPLOYMENT_NOTES_MAX}`"
            :error="errors.notes"
            class="form-grid__full"
          >
            <template #default="{ describedBy, invalid }">
              <textarea
                id="deploy-notes"
                v-model="form.notes"
                class="form-control"
                rows="2"
                placeholder="e.g. Smoke test passed."
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>
        </div>
      </fieldset>

      <p v-if="shipsRelease" class="deploy-form__ships" role="status">
        <AppIcon name="rocket" :size="16" />
        This marks {{ releaseLabel }} as released. Its tasks then stay in it.
      </p>
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="emit('close')">Cancel</button>
      <button type="submit" form="deployment-form" class="btn btn--primary" :disabled="saving">
        {{ saving ? 'Saving…' : shipsRelease ? 'Record and release' : 'Record deployment' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.choice {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-4);
}

.choice .field-legend {
  width: 100%;
}

.choice__option {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 32px;
}

.deploy-form__mono {
  font-family: var(--font-mono);
}

.deploy-form__ships {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-4);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  background: var(--tone-violet-bg);
  color: var(--tone-violet-fg);
  font-size: var(--text-sm);
}
</style>
