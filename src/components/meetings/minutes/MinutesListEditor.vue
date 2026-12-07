<script setup>
/*
 * A list of short texts in the minutes editor (discussion points, observations, decisions): one field
 * per entry, "Add", and a remove button on each. Blank entries are dropped when saving. errors uses
 * the API's field names ("decisions.2").
 */
import { nextTick } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'

const model = defineModel({ type: Array, default: () => [] })

const props = defineProps({
  /** The section, also the field name for errors: discussion, observations, decisions. */
  field: { type: String, required: true },
  label: { type: String, required: true },
  addLabel: { type: String, required: true },
  placeholder: { type: String, default: '' },
  max: { type: Number, default: 50 },
  errors: { type: Object, default: () => ({}) },
})

const inputId = (index) => `minutes-${props.field}-${index}`

async function add() {
  model.value = [...model.value, '']
  await nextTick()
  document.getElementById(inputId(model.value.length - 1))?.focus()
}

async function remove(index) {
  model.value = model.value.filter((_, i) => i !== index)
  await nextTick()
  document.getElementById(inputId(Math.min(index, model.value.length - 1)))?.focus()
}

function update(index, value) {
  model.value = model.value.map((entry, i) => (i === index ? value : entry))
}
</script>

<template>
  <fieldset class="list-editor">
    <legend class="list-editor__label">{{ label }}</legend>
    <ul v-if="model.length" class="list-editor__list">
      <li v-for="(entry, index) in model" :key="index" class="list-editor__row">
        <label class="visually-hidden" :for="inputId(index)">{{ label }} {{ index + 1 }}</label>
        <textarea
          :id="inputId(index)"
          class="form-control list-editor__input"
          rows="2"
          :value="entry"
          :placeholder="placeholder"
          :aria-invalid="Boolean(errors[`${field}.${index}`])"
          :aria-describedby="errors[`${field}.${index}`] ? `${inputId(index)}-error` : undefined"
          :maxlength="1000"
          @input="update(index, $event.target.value)"
        />
        <button type="button" class="icon-btn" :aria-label="`Remove ${label.toLowerCase()} ${index + 1}`" @click="remove(index)">
          <AppIcon name="trash" :size="16" />
        </button>
        <p v-if="errors[`${field}.${index}`]" :id="`${inputId(index)}-error`" class="field-error-text list-editor__error">
          {{ errors[`${field}.${index}`] }}
        </p>
      </li>
    </ul>
    <p v-if="errors[field]" class="field-error-text" role="alert">{{ errors[field] }}</p>
    <button type="button" class="btn btn--ghost btn--sm list-editor__add" :disabled="model.length >= max" @click="add">
      <AppIcon name="plus" :size="14" />
      {{ addLabel }}
    </button>
  </fieldset>
</template>

<style scoped>
.list-editor {
  display: grid;
  gap: var(--space-2);
  min-width: 0;
  margin: 0;
  padding: 0;
  border: 0;
}

.list-editor__label {
  margin-bottom: var(--space-1);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.list-editor__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.list-editor__row {
  display: grid;
  grid-template-columns: 1fr auto;
  align-items: start;
  gap: var(--space-1) var(--space-2);
}

.list-editor__input {
  resize: vertical;
}

.list-editor__error {
  grid-column: 1 / -1;
}

.list-editor__add {
  justify-self: start;
}
</style>
