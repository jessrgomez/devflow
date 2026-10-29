<script setup>
/*
 * Label + control + hint/error, wired up for screen readers.
 * The control goes in the default slot and receives the ARIA attributes:
 *
 *   <FormField id="task-title" label="Title" :error="errors.title" required>
 *     <template #default="{ describedBy, invalid }">
 *       <input id="task-title" class="form-control"
 *              :aria-describedby="describedBy" :aria-invalid="invalid" />
 *     </template>
 *   </FormField>
 */
import { computed } from 'vue'
import AppIcon from './AppIcon.vue'

const props = defineProps({
  /** Must match the id of the control in the slot. */
  id: { type: String, required: true },
  label: { type: String, required: true },
  hint: { type: String, default: '' },
  error: { type: String, default: '' },
  required: { type: Boolean, default: false },
})

const errorId = computed(() => `${props.id}-error`)
const hintId = computed(() => `${props.id}-hint`)
const describedBy = computed(
  () =>
    [props.error ? errorId.value : null, props.hint ? hintId.value : null]
      .filter(Boolean)
      .join(' ') || undefined,
)
</script>

<template>
  <div class="field" :class="{ 'field--invalid': error }">
    <label :for="id" class="field__label">
      {{ label }}
      <span v-if="required" class="field__required" aria-hidden="true">*</span>
    </label>

    <!-- eslint-disable-next-line vue/attribute-hyphenation -- slot props are read as { describedBy } -->
    <slot :describedBy="describedBy" :invalid="error ? 'true' : undefined" />

    <p v-if="error" :id="errorId" class="field__error">
      <AppIcon name="alert" :size="14" />
      {{ error }}
    </p>
    <p v-if="hint" :id="hintId" class="field__hint">{{ hint }}</p>
  </div>
</template>

<style scoped>
.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.field__label {
  color: var(--color-gray-800);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.field__required {
  margin-left: 2px;
  color: var(--tone-red-fg);
}

.field__error {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  color: var(--tone-red-fg);
  font-size: var(--text-sm);
}

.field__error :deep(.app-icon) {
  margin-top: 2px;
}

.field__hint {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}
</style>
