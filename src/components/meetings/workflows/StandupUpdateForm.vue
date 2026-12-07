<script setup>
/*
 * Your own update for a standup day: yesterday, today, dependencies and notes, "I need help", and the
 * existing tasks you completed or plan to work on today. Naming a task never changes it: moving it on
 * the board is still done on the board. `submit` saves and throws on failure (field errors shown here).
 */
import { computed, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import FormField from '@/components/base/FormField.vue'
import TaskChecklist from '@/components/meetings/workflows/TaskChecklist.vue'
import { STANDUP_TASKS_MAX, STANDUP_TEXT_MAX } from '@/constants/meetingTypes.js'
import { standupForm } from '@/utils/meetingWorkflows.js'

const props = defineProps({
  /** Your update for the day, or null for a new one. */
  update: { type: Object, default: null },
  /** The day, to reset the form when it changes. */
  day: { type: String, required: true },
  tasks: { type: Array, default: () => [] },
  userId: { type: String, default: null },
  submit: { type: Function, required: true },
})

const form = reactive(standupForm(null))
const errors = ref({})
const saving = ref(false)
const saveError = ref('')
const snapshot = ref('')
const dirty = computed(() => JSON.stringify(form) !== snapshot.value)
/** The last save was refused because the update changed elsewhere (409): offer the latest. */
const conflict = ref(false)

function reset() {
  Object.assign(form, standupForm(props.update))
  snapshot.value = JSON.stringify(form)
  errors.value = {}
  saveError.value = ''
  conflict.value = false
}

// A new day, or your update saved elsewhere: the form follows, unless you're typing (live refreshes
// never wipe what you typed; a save then shows the conflict). A string key: it changes only when these do.
let shownDay = null
watch(
  () => `${props.day}|${props.update?.id ?? ''}|${props.update?.version ?? ''}`,
  () => {
    const dayChanged = props.day !== shownDay
    shownDay = props.day
    if (dayChanged || !dirty.value) reset()
  },
  { immediate: true },
)

async function save() {
  errors.value = {}
  saveError.value = ''
  if (!form.yesterday.trim() && !form.today.trim() && !form.completedTaskIds.length && !form.todayTaskIds.length) {
    errors.value = { today: 'Say what you did yesterday or what you’ll do today.' }
    document.getElementById('standup-today')?.focus()
    return
  }
  saving.value = true
  conflict.value = false
  try {
    await props.submit({ ...form, yesterday: form.yesterday.trim(), today: form.today.trim(), notes: form.notes.trim() })
    snapshot.value = JSON.stringify(form)
  } catch (err) {
    errors.value = err?.errors ?? {}
    saveError.value = err?.message || 'Something went wrong. Please try again.'
    conflict.value = err?.status === 409
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <form class="standup-form" novalidate aria-labelledby="standup-form-title" @submit.prevent="save">
    <h4 id="standup-form-title" class="standup-form__title">
      {{ update ? 'Your update' : 'Post your update' }}
    </h4>
    <div v-if="saveError" class="form-alert" role="alert">
      <AppIcon name="alert" :size="16" />
      <span>{{ saveError }}</span>
      <button v-if="conflict" type="button" class="btn btn--secondary btn--sm" @click="reset">Load the latest</button>
    </div>
    <fieldset class="form-fieldset standup-form__fields" :disabled="saving">
      <FormField
        id="standup-yesterday"
        label="Yesterday"
        :hint="`What you accomplished and delivered. ${form.yesterday.length} / ${STANDUP_TEXT_MAX}`"
        :error="errors.yesterday"
      >
        <template #default="{ describedBy, invalid }">
          <textarea
            id="standup-yesterday"
            v-model="form.yesterday"
            class="form-control"
            rows="2"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          />
        </template>
      </FormField>
      <TaskChecklist
        id="standup-completed"
        v-model="form.completedTaskIds"
        label="Tasks you completed"
        :tasks="tasks"
        :max="STANDUP_TASKS_MAX"
        :user-id="userId"
      />
      <p v-if="errors.completedTaskIds" class="field-error-text">{{ errors.completedTaskIds }}</p>
      <FormField
        id="standup-today"
        label="Today"
        :hint="`What you plan to work on, and your priorities. ${form.today.length} / ${STANDUP_TEXT_MAX}`"
        :error="errors.today"
      >
        <template #default="{ describedBy, invalid }">
          <textarea
            id="standup-today"
            v-model="form.today"
            class="form-control"
            rows="2"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          />
        </template>
      </FormField>
      <TaskChecklist
        id="standup-planned"
        v-model="form.todayTaskIds"
        label="Tasks planned for today"
        :tasks="tasks"
        :max="STANDUP_TASKS_MAX"
        :user-id="userId"
      />
      <p v-if="errors.todayTaskIds" class="field-error-text">{{ errors.todayTaskIds }}</p>
      <FormField
        id="standup-notes"
        label="Dependencies and notes"
        :hint="`Optional: what you’re waiting on. Report each blocker below. ${form.notes.length} / ${STANDUP_TEXT_MAX}`"
        :error="errors.notes"
      >
        <template #default="{ describedBy, invalid }">
          <textarea
            id="standup-notes"
            v-model="form.notes"
            class="form-control"
            rows="2"
            :aria-describedby="describedBy"
            :aria-invalid="invalid"
          />
        </template>
      </FormField>
      <label class="standup-form__help">
        <input v-model="form.needsHelp" type="checkbox" />
        I need help from the team
      </label>
    </fieldset>
    <div class="standup-form__actions">
      <p class="standup-form__note">Naming a task doesn’t change it: move it on the board when it’s done.</p>
      <button type="submit" class="btn btn--primary btn--sm" :disabled="saving || (update && !dirty)">
        {{ saving ? 'Saving…' : update ? 'Save changes' : 'Post update' }}
      </button>
    </div>
  </form>
</template>

<style scoped>
.standup-form {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
}

.standup-form__title {
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.standup-form__fields {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.standup-form__help {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 40px;
  font-size: var(--text-sm);
}

.standup-form__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.standup-form__note {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}
</style>
