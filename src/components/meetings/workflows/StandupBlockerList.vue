<script setup>
/*
 * A standup's blockers: the ones not yet resolved (from any day) and those reported on this day.
 * Participants report one (what's blocking them, the task or bug it's about, who's responsible, a
 * follow-up date); whoever reported it, whoever is responsible, or someone who may schedule meetings
 * records how it was resolved, or reopens it. No issue is created for a blocker: to report one as a
 * bug, use Issues & Bugs. `report` and `change` save and throw on failure.
 */
import { computed, nextTick, reactive, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import FormField from '@/components/base/FormField.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import TaskStatusBadge from '@/components/tasks/TaskStatusBadge.vue'
import { STANDUP_BLOCKER_MAX } from '@/constants/meetingTypes.js'
import { formatStandupDay } from '@/utils/meetingWorkflows.js'

const props = defineProps({
  blockers: { type: Array, default: () => [] },
  day: { type: String, required: true },
  /** The signed-in user may report blockers on this day. */
  canReport: { type: Boolean, default: false },
  /** meetings.manage: may change any blocker. */
  canManage: { type: Boolean, default: false },
  /** meetings.participate: the reporter and the responsible person change their own. */
  canParticipate: { type: Boolean, default: false },
  open: { type: Boolean, default: true },
  tasks: { type: Array, default: () => [] },
  members: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  userId: { type: String, default: null },
  projectKey: { type: String, required: true },
  report: { type: Function, required: true },
  change: { type: Function, required: true },
})

const nameOf = (id) => (id ? props.usersById[id]?.name ?? 'Someone' : '')

// ---------- Reporting ----------
const adding = ref(false)
const draft = reactive({ description: '', taskId: '', responsibleId: '', followUpDate: '' })
const draftErrors = ref({})
const draftError = ref('')
const saving = ref(false)

/** After a form closes: back to "Report a blocker", the blocker's own button, or the heading. */
async function focusAfter(blockerId) {
  await nextTick()
  const target = (blockerId && document.getElementById(`blocker-action-${blockerId}`)) || document.getElementById('blocker-report')
  ;(target ?? document.getElementById('blockers-title'))?.focus()
}

function stopReport() {
  adding.value = false
  focusAfter(null)
}

function startReport() {
  Object.assign(draft, { description: '', taskId: '', responsibleId: '', followUpDate: '' })
  draftErrors.value = {}
  draftError.value = ''
  adding.value = true
  requestAnimationFrame(() => document.getElementById('blocker-description')?.focus())
}

async function saveReport() {
  draftErrors.value = {}
  draftError.value = ''
  if (!draft.description.trim()) {
    draftErrors.value = { description: 'Say what’s blocking you.' }
    document.getElementById('blocker-description')?.focus()
    return
  }
  saving.value = true
  try {
    await props.report({
      description: draft.description.trim(),
      taskId: draft.taskId || null,
      responsibleId: draft.responsibleId || null,
      followUpDate: draft.followUpDate || null,
    })
    stopReport()
  } catch (err) {
    draftErrors.value = err?.errors ?? {}
    draftError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

// ---------- Resolving ----------
const resolving = ref('')
const resolution = ref('')
const resolveError = ref('')
const busy = ref('')

function mayChange(blocker) {
  if (!props.open) return false
  if (props.canManage) return true
  return props.canParticipate && (blocker.reportedBy === props.userId || blocker.responsibleId === props.userId)
}

function startResolve(blocker) {
  resolving.value = blocker.id
  resolution.value = ''
  resolveError.value = ''
  requestAnimationFrame(() => document.getElementById(`blocker-resolution-${blocker.id}`)?.focus())
}

async function saveResolve(blocker) {
  if (!resolution.value.trim()) {
    resolveError.value = 'Say how it was resolved.'
    return
  }
  busy.value = blocker.id
  try {
    await props.change(blocker, { resolved: true, resolution: resolution.value.trim() })
    resolving.value = ''
    focusAfter(blocker.id)
  } catch (err) {
    resolveError.value = err?.errors?.resolution || err?.message || 'Something went wrong. Please try again.'
  } finally {
    busy.value = ''
  }
}

async function reopen(blocker) {
  busy.value = blocker.id
  try {
    await props.change(blocker, { resolved: false })
    focusAfter(blocker.id)
  } catch {
    // The parent shows the error.
  } finally {
    busy.value = ''
  }
}

const active = computed(() => props.blockers.filter((blocker) => !blocker.resolvedAt))
const resolved = computed(() => props.blockers.filter((blocker) => blocker.resolvedAt))
</script>

<template>
  <section class="blockers" aria-labelledby="blockers-title">
    <div class="blockers__header">
      <h4 id="blockers-title" class="blockers__title" tabindex="-1">Blockers ({{ active.length }} open)</h4>
      <button
        v-if="canReport && !adding"
        id="blocker-report"
        type="button"
        class="btn btn--secondary btn--sm"
        @click="startReport"
      >
        <AppIcon name="plus" :size="14" />
        Report a blocker
      </button>
    </div>

    <form v-if="adding" class="blockers__form" novalidate @submit.prevent="saveReport">
      <div v-if="draftError" class="form-alert" role="alert">
        <AppIcon name="alert" :size="16" />
        <span>{{ draftError }}</span>
      </div>
      <fieldset class="form-fieldset blockers__fields" :disabled="saving">
        <FormField
          id="blocker-description"
          label="What’s blocking you"
          :hint="`${draft.description.length} / ${STANDUP_BLOCKER_MAX}`"
          :error="draftErrors.description"
          required
          class="blockers__wide"
        >
          <template #default="{ describedBy, invalid }">
            <textarea
              id="blocker-description"
              v-model="draft.description"
              class="form-control"
              rows="2"
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
              aria-required="true"
            />
          </template>
        </FormField>
        <FormField id="blocker-task" label="Task or bug it’s about" hint="Optional" :error="draftErrors.taskId">
          <template #default="{ describedBy, invalid }">
            <select id="blocker-task" v-model="draft.taskId" class="form-control" :aria-describedby="describedBy" :aria-invalid="invalid">
              <option value="">None</option>
              <option v-for="task in tasks" :key="task.id" :value="task.id">{{ task.key }}: {{ task.title }}</option>
            </select>
          </template>
        </FormField>
        <FormField id="blocker-responsible" label="Who can unblock it" hint="Optional: they’re notified" :error="draftErrors.responsibleId">
          <template #default="{ describedBy, invalid }">
            <select
              id="blocker-responsible"
              v-model="draft.responsibleId"
              class="form-control"
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
            >
              <option value="">Nobody yet</option>
              <option v-for="member in members" :key="member.id" :value="member.id">{{ member.name }}</option>
            </select>
          </template>
        </FormField>
        <FormField id="blocker-follow-up" label="Follow up on" hint="Optional" :error="draftErrors.followUpDate">
          <template #default="{ describedBy, invalid }">
            <input
              id="blocker-follow-up"
              v-model="draft.followUpDate"
              class="form-control"
              type="date"
              :min="day"
              :aria-describedby="describedBy"
              :aria-invalid="invalid"
            />
          </template>
        </FormField>
      </fieldset>
      <p class="blockers__note">This records the blocker only. To report it as a bug, use Issues &amp; Bugs.</p>
      <div class="blockers__actions">
        <button type="button" class="btn btn--ghost btn--sm" :disabled="saving" @click="stopReport">Cancel</button>
        <button type="submit" class="btn btn--primary btn--sm" :disabled="saving">
          {{ saving ? 'Saving…' : 'Report blocker' }}
        </button>
      </div>
    </form>

    <p v-if="!blockers.length && !adding" class="blockers__empty">No blockers. Nothing is in anyone’s way.</p>
    <ul v-else class="blockers__list">
      <li v-for="blocker in [...active, ...resolved]" :key="blocker.id" class="blocker" :class="{ 'is-resolved': blocker.resolvedAt }">
        <div class="blocker__main">
          <p class="blocker__text">
            <BaseBadge :tone="blocker.resolvedAt ? 'teal' : 'amber'" dot>{{ blocker.resolvedAt ? 'Resolved' : 'Open' }}</BaseBadge>
            <span>{{ blocker.description }}</span>
          </p>
          <p class="blocker__meta">
            <template v-if="blocker.task">
              <TaskKeyLink :task="{ key: blocker.task.key, type: blocker.task.type }" :project-key="projectKey" />
              <TaskStatusBadge :status="blocker.task.status" />
            </template>
            <span v-else-if="blocker.taskHidden">About a bug you can’t see</span>
            <span>Reported by {{ nameOf(blocker.reportedBy) }} on {{ formatStandupDay(blocker.date) }}</span>
            <span v-if="blocker.responsibleId">Responsible: {{ nameOf(blocker.responsibleId) }}</span>
            <span v-if="blocker.followUpDate">Follow up {{ formatStandupDay(blocker.followUpDate) }}</span>
          </p>
          <p v-if="blocker.resolvedAt" class="blocker__resolution">
            Resolved by {{ nameOf(blocker.resolvedBy) }}: {{ blocker.resolution }}
          </p>
          <div v-if="resolving === blocker.id" class="blocker__resolve">
            <label :for="`blocker-resolution-${blocker.id}`" class="blocker__resolve-label">How was it resolved?</label>
            <textarea
              :id="`blocker-resolution-${blocker.id}`"
              v-model="resolution"
              class="form-control"
              rows="2"
              :maxlength="STANDUP_BLOCKER_MAX"
              :aria-invalid="Boolean(resolveError)"
              :aria-describedby="resolveError ? `blocker-resolution-error-${blocker.id}` : undefined"
            />
            <p v-if="resolveError" :id="`blocker-resolution-error-${blocker.id}`" class="field-error-text" role="alert">
              {{ resolveError }}
            </p>
            <div class="blockers__actions">
              <button type="button" class="btn btn--ghost btn--sm" @click="resolving = ''; focusAfter(blocker.id)">
                Cancel
              </button>
              <button type="button" class="btn btn--primary btn--sm" :disabled="busy === blocker.id" @click="saveResolve(blocker)">
                Mark resolved
              </button>
            </div>
          </div>
        </div>
        <div v-if="mayChange(blocker) && resolving !== blocker.id" class="blocker__actions">
          <button
            v-if="!blocker.resolvedAt"
            :id="`blocker-action-${blocker.id}`"
            type="button"
            class="btn btn--secondary btn--sm"
            :disabled="busy === blocker.id"
            @click="startResolve(blocker)"
          >
            Resolve
          </button>
          <button
            v-else
            :id="`blocker-action-${blocker.id}`"
            type="button"
            class="btn btn--ghost btn--sm"
            :disabled="busy === blocker.id"
            @click="reopen(blocker)"
          >
            Reopen
          </button>
        </div>
      </li>
    </ul>
  </section>
</template>

<style scoped>
.blockers {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
}

.blockers__header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.blockers__title {
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.blockers__form {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.blockers__fields {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: var(--space-3);
}

.blockers__wide {
  grid-column: 1 / -1;
}

.blockers__note,
.blockers__empty {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.blockers__empty {
  font-size: var(--text-sm);
}

.blockers__actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
}

.blockers__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.blocker {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
  font-size: var(--text-sm);
}

.blocker.is-resolved {
  opacity: 0.8;
}

.blocker__main {
  display: flex;
  flex: 1 1 240px;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.blocker__text {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  overflow-wrap: anywhere;
}

.blocker__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
}

.blocker__resolution {
  color: var(--color-text-secondary);
  overflow-wrap: anywhere;
}

.blocker__resolve {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.blocker__resolve-label {
  font-weight: var(--weight-medium);
}

.blocker__actions {
  display: flex;
  gap: var(--space-2);
}
</style>
