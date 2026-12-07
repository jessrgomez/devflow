<script setup>
/*
 * Writing minutes (a new draft, a draft, or a revision of published minutes): the meeting's information
 * (filled in from the meeting, correctable: title, times, organizer, who attended), objectives, agenda
 * topics with notes, discussion points, observations, decisions, action items and the next meeting.
 *
 * An action item can be linked to an existing task, story or bug of the project ("Link task") or to a
 * new one ("Create task": the board's own form, then linked); nothing is created otherwise. A linked
 * item follows its task's status. "Save draft" keeps it; "Publish" (organizers and meetings managers)
 * saves and publishes. Closing with unsaved changes asks first. The parent sends the requests and gives
 * back the API's errors (serverErrors), shown at their fields.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import FormField from '@/components/base/FormField.vue'
import MemberChecklist from '@/components/base/MemberChecklist.vue'
import MinutesListEditor from '@/components/meetings/minutes/MinutesListEditor.vue'
import TaskPickerDialog from '@/components/meetings/minutes/TaskPickerDialog.vue'
import TaskFormDialog from '@/components/tasks/TaskFormDialog.vue'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import { getMeetingTypeMeta } from '@/constants/meetingTypes.js'
import { createTask } from '@/services/taskService.js'
import { useToastStore } from '@/stores/toastStore.js'
import {
  ITEM_PRIORITIES,
  ITEM_STATUSES,
  MINUTES_LIMITS,
  contentForSave,
  editableContent,
  emptyItem,
  minutesDateLabel,
  validateMinutes,
} from '@/utils/meetingMinutes.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  /** 'create' (new minutes), 'draft' or 'revision'. */
  mode: { type: String, default: 'create' },
  /** The content to start from (template, draft). */
  initial: { type: Object, default: null },
  project: { type: Object, required: true },
  /** The project's members (for organizer, attendees and owners). */
  members: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  /** Linked tasks already known, by id (for their keys). */
  tasks: { type: Object, default: () => ({}) },
  currentUserId: { type: String, default: null },
  canPublish: { type: Boolean, default: false },
  canCreateTasks: { type: Boolean, default: false },
  busy: { type: Boolean, default: false },
  /** The API's errors by field, from the last save. */
  serverErrors: { type: Object, default: () => ({}) },
  /** Ids of action items already published: their status is updated on the published minutes. */
  publishedItemIds: { type: Array, default: () => [] },
})

const emit = defineEmits(['save', 'publish', 'close'])
const toast = useToastStore()
const confirmDiscard = useDiscardConfirm()

const form = reactive(editableContent())
const localErrors = ref({})
const errors = computed(() => ({ ...props.serverErrors, ...localErrors.value }))
const knownTasks = reactive({})
let startedFrom = ''

// Filled in once each time the editor opens (never while someone types).
watch(
  () => props.open,
  async (open) => {
    if (!open) return
    Object.assign(form, editableContent(props.initial ?? {}))
    Object.assign(knownTasks, props.tasks)
    localErrors.value = {}
    startedFrom = JSON.stringify(contentForSave(form))
    await nextTick()
    document.getElementById('minutes-title')?.focus()
  },
  { immediate: true },
)

const isDirty = computed(() => JSON.stringify(contentForSave(form)) !== startedFrom)
const title = computed(() =>
  props.mode === 'create' ? 'Write minutes' : props.mode === 'revision' ? 'Revise minutes' : 'Edit draft minutes',
)

async function confirmClose() {
  if (props.busy) return false
  return !isDirty.value || (await confirmDiscard('Discard your changes to these minutes?'))
}

async function close() {
  if (await confirmClose()) emit('close')
}

async function submit(kind) {
  localErrors.value = validateMinutes(form)
  if (Object.keys(localErrors.value).length) {
    await nextTick()
    document.querySelector('.minutes-editor [aria-invalid="true"]')?.focus()
    return
  }
  emit(kind, contentForSave(form))
}

/** After a successful save, the current content is the saved one. */
function markSaved() {
  startedFrom = JSON.stringify(contentForSave(form))
}
defineExpose({ markSaved })

// ---------- Agenda ----------
async function addTopic() {
  form.agenda.push({ title: '', notes: '' })
  await nextTick()
  document.getElementById(`minutes-agenda-${form.agenda.length - 1}`)?.focus()
}
async function removeTopic(index) {
  form.agenda.splice(index, 1)
  await nextTick()
  const next = Math.min(index, form.agenda.length - 1)
  document.getElementById(next >= 0 ? `minutes-agenda-${next}` : 'minutes-objectives')?.focus()
}

// ---------- Action items ----------
async function addItem() {
  form.actionItems.push(emptyItem())
  await nextTick()
  document.getElementById(`minutes-item-${form.actionItems.length - 1}`)?.focus()
}
async function removeItem(index) {
  form.actionItems.splice(index, 1)
  await nextTick()
  const next = Math.min(index, form.actionItems.length - 1)
  document.getElementById(next >= 0 ? `minutes-item-${next}` : 'minutes-next-date')?.focus()
}

/** After linking or unlinking, the focus goes to the item's task controls (the buttons changed). */
async function focusTask(index) {
  await nextTick()
  document.querySelectorAll('.minutes-editor__task')[index]?.querySelector('button')?.focus()
}

const picker = reactive({ open: false, index: -1 })
const linkedIds = computed(() => form.actionItems.map((item) => item.taskId).filter(Boolean))
function openPicker(index) {
  picker.index = index
  picker.open = true
}
function onPick(task) {
  const item = form.actionItems[picker.index]
  if (!item) return
  item.taskId = task.id
  knownTasks[task.id] = { id: task.id, key: task.key, title: task.title, type: task.type, status: task.status }
  if (!item.title.trim()) item.title = task.title.slice(0, MINUTES_LIMITS.itemTitle)
  focusTask(picker.index)
}
function unlink(index) {
  form.actionItems[index].taskId = null
  focusTask(index)
}

const taskForm = reactive({ open: false, index: -1 })
function openTaskForm(index) {
  taskForm.index = index
  taskForm.open = true
}
async function createItemTask({ projectId, ...fields }) {
  const created = await createTask(projectId, fields)
  const item = form.actionItems[taskForm.index]
  if (item) {
    item.taskId = created.id
    knownTasks[created.id] = { id: created.id, key: created.key, title: created.title, type: created.type, status: created.status }
    if (!item.title.trim()) item.title = created.title.slice(0, MINUTES_LIMITS.itemTitle)
    toast.success(`Created ${created.key}. It’s linked when you save the minutes.`)
    focusTask(taskForm.index)
  }
  return created
}
const taskLabel = (id) => knownTasks[id]?.key ?? 'Linked task'
</script>

<template>
  <BaseDialog :open="open" :title="title" size="lg" :before-close="confirmClose" @close="emit('close')">
    <form id="minutes-form" class="minutes-editor" novalidate @submit.prevent="submit('save')">
      <fieldset class="form-fieldset" :disabled="busy">
        <h3 class="minutes-editor__section">Meeting information</h3>
        <div class="form-grid form-grid--2">
          <FormField id="minutes-title" label="Title" :error="errors.title" required class="form-grid__full">
            <template #default="{ describedBy, invalid }">
              <input
                id="minutes-title"
                v-model="form.title"
                class="form-control"
                type="text"
                :maxlength="MINUTES_LIMITS.title"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
                aria-required="true"
              />
            </template>
          </FormField>
          <div class="minutes-editor__fact">
            <span class="minutes-editor__fact-label">Date</span>
            <span>{{ form.date ? minutesDateLabel(form.date) : '' }} <span class="minutes-editor__muted">({{ form.timeZone }})</span></span>
          </div>
          <div class="minutes-editor__fact">
            <span class="minutes-editor__fact-label">Kind of meeting</span>
            <span>{{ getMeetingTypeMeta(form.meetingType).label }}</span>
          </div>
          <FormField id="minutes-start" label="Started" :error="errors.startTime">
            <template #default="{ describedBy, invalid }">
              <input id="minutes-start" v-model="form.startTime" class="form-control" type="time" :aria-describedby="describedBy" :aria-invalid="invalid" />
            </template>
          </FormField>
          <FormField id="minutes-end" label="Ended" :error="errors.endTime">
            <template #default="{ describedBy, invalid }">
              <input id="minutes-end" v-model="form.endTime" class="form-control" type="time" :aria-describedby="describedBy" :aria-invalid="invalid" />
            </template>
          </FormField>
          <FormField id="minutes-organizer" label="Organizer" :error="errors.organizerId" class="form-grid__full">
            <template #default="{ describedBy, invalid }">
              <select id="minutes-organizer" v-model="form.organizerId" class="form-control" :aria-describedby="describedBy" :aria-invalid="invalid">
                <option :value="null">Not recorded</option>
                <option v-for="member in members" :key="member.id" :value="member.id">{{ member.name }}</option>
              </select>
            </template>
          </FormField>
        </div>
        <fieldset class="minutes-editor__group">
          <legend class="minutes-editor__label">Attendees <span class="minutes-editor__muted">({{ form.attendeeIds.length }})</span></legend>
          <MemberChecklist v-model="form.attendeeIds" :users="members" :current-user-id="currentUserId" first-id="minutes-attendees" />
          <p v-if="errors.attendeeIds" class="field-error-text">{{ errors.attendeeIds }}</p>
        </fieldset>

        <h3 class="minutes-editor__section">Meeting content</h3>
        <FormField id="minutes-objectives" label="Objectives" :error="errors.objectives" :hint="`${form.objectives.length} / ${MINUTES_LIMITS.text}`">
          <template #default="{ describedBy, invalid }">
            <textarea id="minutes-objectives" v-model="form.objectives" class="form-control" rows="3" :aria-describedby="describedBy" :aria-invalid="invalid" />
          </template>
        </FormField>

        <fieldset class="minutes-editor__group">
          <legend class="minutes-editor__label">Agenda</legend>
          <ol v-if="form.agenda.length" class="minutes-editor__topics">
            <li v-for="(topic, index) in form.agenda" :key="index" class="minutes-editor__topic">
              <div class="minutes-editor__topic-fields">
                <label class="visually-hidden" :for="`minutes-agenda-${index}`">Topic {{ index + 1 }}</label>
                <input
                  :id="`minutes-agenda-${index}`"
                  v-model="topic.title"
                  class="form-control"
                  type="text"
                  placeholder="Topic"
                  :maxlength="MINUTES_LIMITS.title"
                  :aria-invalid="Boolean(errors[`agenda.${index}.title`])"
                />
                <label class="visually-hidden" :for="`minutes-agenda-notes-${index}`">Notes on topic {{ index + 1 }}</label>
                <textarea
                  :id="`minutes-agenda-notes-${index}`"
                  v-model="topic.notes"
                  class="form-control"
                  rows="2"
                  placeholder="What was said about it"
                  :maxlength="MINUTES_LIMITS.agendaNotes"
                  :aria-invalid="Boolean(errors[`agenda.${index}.notes`])"
                />
                <p v-if="errors[`agenda.${index}.title`]" class="field-error-text">{{ errors[`agenda.${index}.title`] }}</p>
                <p v-if="errors[`agenda.${index}.notes`]" class="field-error-text">{{ errors[`agenda.${index}.notes`] }}</p>
              </div>
              <button type="button" class="icon-btn" :aria-label="`Remove topic ${index + 1}`" @click="removeTopic(index)">
                <AppIcon name="trash" :size="16" />
              </button>
            </li>
          </ol>
          <button type="button" class="btn btn--ghost btn--sm minutes-editor__add" :disabled="form.agenda.length >= MINUTES_LIMITS.agenda" @click="addTopic">
            <AppIcon name="plus" :size="14" />
            Add topic
          </button>
        </fieldset>

        <MinutesListEditor v-model="form.discussion" field="discussion" label="Discussion points" add-label="Add a point" :errors="errors" />
        <MinutesListEditor v-model="form.observations" field="observations" label="Important observations" add-label="Add an observation" :errors="errors" />
        <MinutesListEditor v-model="form.decisions" field="decisions" label="Decisions made" add-label="Add a decision" :errors="errors" />

        <fieldset class="minutes-editor__group">
          <legend class="minutes-editor__label">Action items <span class="minutes-editor__muted">({{ form.actionItems.length }})</span></legend>
          <p v-if="errors.actionItems" class="field-error-text">{{ errors.actionItems }}</p>
          <ul v-if="form.actionItems.length" class="minutes-editor__items">
            <li v-for="(item, index) in form.actionItems" :key="item.id ?? `new-${index}`" class="minutes-editor__item">
              <div class="minutes-editor__item-head">
                <label class="visually-hidden" :for="`minutes-item-${index}`">Action item {{ index + 1 }}</label>
                <input
                  :id="`minutes-item-${index}`"
                  v-model="item.title"
                  class="form-control"
                  type="text"
                  placeholder="What needs doing"
                  :maxlength="MINUTES_LIMITS.itemTitle"
                  :aria-invalid="Boolean(errors[`actionItems.${index}.title`])"
                />
                <button type="button" class="icon-btn" :aria-label="`Remove action item ${index + 1}`" @click="removeItem(index)">
                  <AppIcon name="trash" :size="16" />
                </button>
              </div>
              <p v-if="errors[`actionItems.${index}.title`]" class="field-error-text">{{ errors[`actionItems.${index}.title`] }}</p>
              <label class="visually-hidden" :for="`minutes-item-description-${index}`">Description of action item {{ index + 1 }}</label>
              <textarea
                :id="`minutes-item-description-${index}`"
                v-model="item.description"
                class="form-control"
                rows="2"
                placeholder="Details (optional)"
                :maxlength="MINUTES_LIMITS.itemDescription"
                :aria-invalid="Boolean(errors[`actionItems.${index}.description`])"
              />
              <p v-if="errors[`actionItems.${index}.description`]" class="field-error-text">{{ errors[`actionItems.${index}.description`] }}</p>
              <p v-if="errors[`actionItems.${index}.dueDate`]" class="field-error-text">{{ errors[`actionItems.${index}.dueDate`] }}</p>
              <div class="minutes-editor__item-fields">
                <label :for="`minutes-item-owner-${index}`">
                  <span class="minutes-editor__small-label">Owner</span>
                  <select :id="`minutes-item-owner-${index}`" v-model="item.ownerId" class="form-control" :aria-invalid="Boolean(errors[`actionItems.${index}.ownerId`])">
                    <option :value="null">Unassigned</option>
                    <option v-for="member in members" :key="member.id" :value="member.id">{{ member.name }}</option>
                  </select>
                </label>
                <label :for="`minutes-item-priority-${index}`">
                  <span class="minutes-editor__small-label">Priority</span>
                  <select :id="`minutes-item-priority-${index}`" v-model="item.priority" class="form-control">
                    <option v-for="option in ITEM_PRIORITIES" :key="option.value" :value="option.value">{{ option.label }}</option>
                  </select>
                </label>
                <label :for="`minutes-item-due-${index}`">
                  <span class="minutes-editor__small-label">Due</span>
                  <input :id="`minutes-item-due-${index}`" v-model="item.dueDate" class="form-control" type="date" />
                </label>
                <label :for="`minutes-item-status-${index}`">
                  <span class="minutes-editor__small-label">Status</span>
                  <select
                    :id="`minutes-item-status-${index}`"
                    v-model="item.status"
                    class="form-control"
                    :disabled="Boolean(item.taskId) || publishedItemIds.includes(item.id)"
                    :title="publishedItemIds.includes(item.id) ? 'Already published: its owner updates its status on the minutes.' : undefined"
                  >
                    <option v-for="option in ITEM_STATUSES" :key="option.value" :value="option.value">{{ option.label }}</option>
                  </select>
                </label>
              </div>
              <p v-if="errors[`actionItems.${index}.taskId`]" class="field-error-text">{{ errors[`actionItems.${index}.taskId`] }}</p>
              <div class="minutes-editor__task">
                <template v-if="item.taskId">
                  <span class="minutes-editor__linked"><AppIcon name="link" :size="14" /> {{ taskLabel(item.taskId) }}</span>
                  <span class="minutes-editor__muted">The item follows this task’s status.</span>
                  <button type="button" class="btn btn--ghost btn--sm" @click="unlink(index)">Unlink</button>
                </template>
                <template v-else>
                  <button type="button" class="btn btn--ghost btn--sm" @click="openPicker(index)">
                    <AppIcon name="link" :size="14" />
                    Link task
                  </button>
                  <button v-if="canCreateTasks" type="button" class="btn btn--ghost btn--sm" @click="openTaskForm(index)">
                    <AppIcon name="plus" :size="14" />
                    Create task
                  </button>
                </template>
              </div>
            </li>
          </ul>
          <button type="button" class="btn btn--ghost btn--sm minutes-editor__add" :disabled="form.actionItems.length >= MINUTES_LIMITS.items" @click="addItem">
            <AppIcon name="plus" :size="14" />
            Add action item
          </button>
        </fieldset>

        <h3 class="minutes-editor__section">Next meeting</h3>
        <div class="form-grid form-grid--2">
          <FormField id="minutes-next-date" label="Date" :error="errors.nextMeetingDate">
            <template #default="{ describedBy, invalid }">
              <input id="minutes-next-date" v-model="form.nextMeetingDate" class="form-control" type="date" :aria-describedby="describedBy" :aria-invalid="invalid" />
            </template>
          </FormField>
          <FormField id="minutes-next-time" label="Time" :error="errors.nextMeetingTime">
            <template #default="{ describedBy, invalid }">
              <input id="minutes-next-time" v-model="form.nextMeetingTime" class="form-control" type="time" :aria-describedby="describedBy" :aria-invalid="invalid" />
            </template>
          </FormField>
          <FormField id="minutes-next-note" label="Note" :error="errors.nextMeetingNote" class="form-grid__full">
            <template #default="{ describedBy, invalid }">
              <input id="minutes-next-note" v-model="form.nextMeetingNote" class="form-control" type="text" :maxlength="MINUTES_LIMITS.note" placeholder="Room, topic or anything to prepare" :aria-describedby="describedBy" :aria-invalid="invalid" />
            </template>
          </FormField>
        </div>
      </fieldset>
    </form>

    <template #footer>
      <button type="button" class="btn btn--secondary" :disabled="busy" @click="close">Cancel</button>
      <button type="submit" form="minutes-form" class="btn" :class="canPublish ? 'btn--secondary' : 'btn--primary'" :disabled="busy">
        {{ busy ? 'Saving…' : 'Save draft' }}
      </button>
      <button v-if="canPublish" type="button" class="btn btn--primary" :disabled="busy" @click="submit('publish')">
        {{ mode === 'revision' ? 'Publish revision' : 'Publish' }}
      </button>
    </template>

    <TaskPickerDialog :open="picker.open" :project="project" :linked-ids="linkedIds" @pick="onPick" @close="picker.open = false" />
    <TaskFormDialog
      v-if="canCreateTasks"
      :open="taskForm.open"
      :projects="[project]"
      :locked-project-id="project.id"
      :default-assignee-id="form.actionItems[taskForm.index]?.ownerId ?? currentUserId"
      :users-by-id="usersById"
      :submit="createItemTask"
      @close="taskForm.open = false"
    />
  </BaseDialog>
</template>

<style scoped>
.minutes-editor {
  display: grid;
  gap: var(--space-4);
}

.minutes-editor .form-fieldset {
  display: grid;
  gap: var(--space-4);
}

.minutes-editor__section {
  padding-bottom: var(--space-1);
  border-bottom: 1px solid var(--color-border);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.02em;
  text-transform: uppercase;
}

.minutes-editor__fact {
  display: grid;
  gap: 2px;
}

.minutes-editor__fact-label,
.minutes-editor__label {
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.minutes-editor__muted {
  color: var(--color-text-muted);
  font-weight: var(--weight-regular);
}

.minutes-editor__group {
  display: grid;
  gap: var(--space-2);
  min-width: 0;
  margin: 0;
  padding: 0;
  border: 0;
}

.minutes-editor__topics,
.minutes-editor__items {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.minutes-editor__topic {
  display: grid;
  grid-template-columns: 1fr auto;
  align-items: start;
  gap: var(--space-2);
}

.minutes-editor__topic-fields {
  display: grid;
  gap: var(--space-1);
  min-width: 0;
}

.minutes-editor__item {
  display: grid;
  gap: var(--space-2);
  min-width: 0;
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.minutes-editor__item-head {
  display: grid;
  grid-template-columns: 1fr auto;
  gap: var(--space-2);
}

.minutes-editor__item-fields {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 140px), 1fr));
  gap: var(--space-2);
}

.minutes-editor__small-label {
  display: block;
  margin-bottom: 2px;
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
}

.minutes-editor__task {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-sm);
}

.minutes-editor__linked {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-weight: var(--weight-semibold);
}

.minutes-editor__add {
  justify-self: start;
}
</style>
