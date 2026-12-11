<script setup>
/*
 * "Minutes of Meeting" on an opened meeting: one set of minutes per date it met (a repeating meeting
 * has a date picker), written in DevFlow or uploaded as documents (PDF, .docx, text).
 *
 * Draft → Publish (revision 1) → Start revision / Publish revision (2, 3...) → Archive. A published
 * version is never overwritten: revising works on a copy while the published one stays shown, and
 * every revision stays viewable (Revision history). Exports: PDF and Word (the draft too, for writers).
 * Who may do what comes from the API (canWrite, canManage, permissions on each set of minutes), which
 * checks every request again. ?minutes=<date> (DevFlow Bot's link in Team Chat) opens that date.
 * Updates live ("meeting.minutes"). Not shown in demo mode (the parent decides); in the Android app
 * exports and documents can't be opened yet (nativeApp.js says so).
 *
 * Android app (Step 1A): the dates, each date's minutes and each revision opened are kept on the phone
 * (documents as metadata only). Offline they're shown read-only with when they were saved on this phone
 * (a local copy, never synced back): nothing can be written, published, revised, archived, exported,
 * uploaded or removed, and action items can't change status.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import MinutesEditor from '@/components/meetings/minutes/MinutesEditor.vue'
import MinutesView from '@/components/meetings/minutes/MinutesView.vue'
import OfflineNote from '@/components/meetings/OfflineNote.vue'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { offlineProblemOf, syncNoteOf, useMeetingsPageData, useSavedAsyncData } from '@/composables/useMeetingsPageData.js'
import { FILES_UNAVAILABLE_MESSAGE } from '@/platform/nativeApp.js'
import { isAndroidShell } from '@/platform/platform.js'
import { deleteMeetingAttachment } from '@/services/meetingService.js'
import {
  archiveMinutes,
  createMinutes,
  discardMinutesDraft,
  fetchMinutesTemplate,
  minutesExportUrl,
  publishMinutes,
  reviseMinutes,
  saveMinutesDraft,
  updateMinutesItem,
  uploadMinutesDocument,
} from '@/services/meetingMinutesService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useConfirmStore } from '@/stores/confirmStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { formatDateTime } from '@/utils/dates.js'
import { describeFile } from '@/utils/meetingAttachments.js'
import {
  apiFieldErrors,
  dateOptionLabel,
  initialMinutesDate,
  minutesDateLabel,
  minutesStatusMeta,
} from '@/utils/meetingMinutes.js'

const props = defineProps({
  meeting: { type: Object, required: true },
  project: { type: Object, required: true },
  /** tasks.create: "Create task" for an action item. */
  canCreateTasks: { type: Boolean, default: false },
})

const route = useRoute()
const auth = useAuthStore()
const workspace = useWorkspaceStore()
const confirm = useConfirmStore()
const toast = useToastStore()

const inApp = isAndroidShell()
const headingId = computed(() => `minutes-${props.meeting.id}`)
const pickerId = computed(() => `minutes-date-${props.meeting.id}`)
const today = (() => {
  const now = new Date()
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`
})()

// ---------- The dates ----------
const pageData = useMeetingsPageData()
const overview = useSavedAsyncData(
  () => props.meeting.id,
  () => pageData.loadMinutesOverview(props.meeting),
)
const dates = computed(() => (Array.isArray(overview.data.value?.dates) ? overview.data.value.dates : []))
/** Writing and managing need the server: never offline (the phone's copy says false too). */
const canWrite = computed(() => Boolean(overview.data.value?.canWrite) && !props.meeting.cancelledAt && !auth.isOffline)
const canManage = computed(() => Boolean(overview.data.value?.canManage) && !props.meeting.cancelledAt && !auth.isOffline)
const selectedDate = ref(null)
const entry = computed(() => dates.value.find((item) => item.date === selectedDate.value) ?? null)

watch(dates, (list) => {
  if (!list.length) return
  if (selectedDate.value && list.some((item) => item.date === selectedDate.value)) return
  const requested = route.query.meeting === props.meeting.id && typeof route.query.minutes === 'string' ? route.query.minutes : null
  selectedDate.value = initialMinutesDate(list, requested, today)
})

// ---------- One date's minutes ----------
const detailKey = computed(() => (entry.value?.minutes ? `${props.meeting.id}|${entry.value.date}` : null))
const detail = useSavedAsyncData(detailKey, (key) => pageData.loadMinutes(props.meeting, key.slice(key.lastIndexOf('|') + 1)))
const minutes = computed(() => (detailKey.value ? detail.data.value : null))
const permissions = computed(() => (auth.isOffline ? {} : minutes.value?.permissions ?? {}))

// ---------- The phone's copy (Android app) ----------
/** The minutes shown, else the dates: whichever came from the phone says when it was kept. */
const savedShown = computed(() => (minutes.value && detail.saved.value?.fromCache ? detail.saved.value : overview.saved.value))
const syncNote = computed(() =>
  syncNoteOf(savedShown.value, 'Offline, read-only. Writing, publishing and exporting minutes need a connection.'),
)
const overviewProblem = computed(() =>
  overview.status.value === 'error'
    ? offlineProblemOf(overview.error.value, 'This meeting’s minutes haven’t been saved on this phone yet. Open the meeting once while online.')
    : null,
)
const detailProblem = computed(() =>
  detailKey.value && detail.status.value === 'error'
    ? offlineProblemOf(detail.error.value, 'These minutes haven’t been saved on this phone yet. Open them once while online.')
    : null,
)
// Back online (or offline again): read again, from the server or the phone.
watch(
  () => auth.isOffline,
  () => refreshAll(),
)
const loadingDetail = computed(() => Boolean(detailKey.value) && (detail.status.value === 'idle' || detail.status.value === 'loading'))
const statusMeta = computed(() => minutesStatusMeta(minutes.value?.status))
const shownContent = computed(() => minutes.value?.published?.content ?? minutes.value?.draft ?? null)
const showingDraftOnly = computed(() => Boolean(minutes.value && !minutes.value.published && minutes.value.draft))

useLiveEvents((event) => {
  if (event.type === 'resync' || (event.type === 'meeting.minutes' && event.data?.meetingId === props.meeting.id)) {
    overview.refreshSoon()
    if (detailKey.value) detail.refreshSoon()
  }
})

const person = (id) => (id ? workspace.usersById[id] ?? null : null)
const nameOf = (id) => person(id)?.name ?? 'Someone'
const members = computed(() => workspace.membersOf(props.project))

async function refreshAll() {
  await Promise.all([overview.refresh(), detailKey.value ? detail.refresh() : null])
}

async function focusHeading() {
  await nextTick()
  document.getElementById(headingId.value)?.focus()
}

// ---------- Writing ----------
/**
 * The editor, with what it saves against: id and version of the minutes when it opened (then of each
 * save), never the ones a live refresh brings meanwhile, so someone else's save is a conflict, not
 * overwritten; date: the date it was opened for.
 */
const editor = reactive({ open: false, mode: 'create', initial: null, busy: false, errors: {}, id: null, version: null, date: null })
const editorRef = ref(null)

async function startNew() {
  if (!canWrite.value) return
  try {
    const date = selectedDate.value
    const template = await fetchMinutesTemplate(props.meeting.id, date)
    Object.assign(editor, { open: true, mode: 'create', initial: template, busy: false, errors: {}, id: null, version: null, date })
  } catch (err) {
    toast.error(err.message)
  }
}

function editDraft() {
  if (auth.isOffline) return
  Object.assign(editor, {
    open: true,
    mode: minutes.value.published ? 'revision' : 'draft',
    initial: minutes.value.draft,
    busy: false,
    errors: {},
    id: minutes.value.id,
    version: minutes.value.version,
    date: minutes.value.date,
  })
}

/** Saves (creates the first time); returns the minutes as saved, or null when it failed. */
async function save(content) {
  editor.busy = true
  editor.errors = {}
  try {
    const saved =
      editor.mode === 'create'
        ? await createMinutes(props.meeting.id, editor.date, content)
        : await saveMinutesDraft(editor.id, content, editor.version)
    editor.mode = saved.published ? 'revision' : 'draft'
    editor.id = saved.id
    editor.version = saved.version
    editorRef.value?.markSaved()
    await refreshAll()
    return saved
  } catch (err) {
    editor.errors = apiFieldErrors(err)
    toast.error(
      err.status === 409 && err.code === 'version_conflict'
        ? 'Someone else saved these minutes meanwhile. Your changes are still here: copy what you need, then close and reopen to see theirs.'
        : err.message,
    )
    return null
  } finally {
    editor.busy = false
  }
}

function onEditorClose() {
  editor.open = false
  focusHeading()
}

async function onSave(content) {
  if (await save(content)) {
    toast.success('Draft saved.')
    editor.open = false
    focusHeading()
  }
}

async function onPublish(content) {
  const saved = await save(content)
  if (!saved) return
  editor.busy = true
  try {
    const published = await publishMinutes(editor.id, editor.version)
    toast.success(published.revision > 1 ? `Published revision ${published.revision}.` : 'Minutes published.')
    editor.open = false
    await refreshAll()
    focusHeading()
  } catch (err) {
    toast.error(err.message)
  } finally {
    editor.busy = false
  }
}

// ---------- Publishing, revising, archiving ----------
const acting = ref(false)
async function act(kind) {
  if (auth.isOffline) return
  const current = minutes.value
  const questions = {
    publish: {
      title: current.published ? `Publish revision ${current.revision + 1}?` : 'Publish these minutes?',
      message: 'Everyone who sees this meeting can read them. The people invited are told, and DevFlow Bot posts a link in the project group.',
      confirmLabel: 'Publish',
    },
    discard: current.published
      ? { title: 'Discard this revision?', message: 'The published version stays as it is.', confirmLabel: 'Discard', tone: 'danger' }
      : { title: 'Delete these draft minutes?', message: 'They were never published. This can’t be undone.', confirmLabel: 'Delete', tone: 'danger' },
    archive: {
      title: 'Archive these minutes?',
      message: 'They stay readable, with their history, but can’t be revised any more.',
      confirmLabel: 'Archive',
    },
  }
  if (questions[kind] && !(await confirm.ask({ cancelLabel: 'Not now', ...questions[kind] }))) return
  acting.value = true
  try {
    if (kind === 'publish') await publishMinutes(current.id, current.version)
    if (kind === 'revise') {
      const revised = await reviseMinutes(current.id, current.version)
      Object.assign(editor, {
        open: true,
        mode: 'revision',
        initial: revised.draft,
        busy: false,
        errors: {},
        id: revised.id,
        version: revised.version,
        date: revised.date,
      })
    }
    if (kind === 'discard') await discardMinutesDraft(current.id, current.version)
    if (kind === 'archive') await archiveMinutes(current.id, current.version)
    const done = { publish: 'Minutes published.', discard: current.published ? 'Revision discarded.' : 'Draft deleted.', archive: 'Minutes archived.' }
    if (done[kind]) toast.success(done[kind])
  } catch (err) {
    toast.error(err.message)
  } finally {
    acting.value = false
    await refreshAll()
    if (kind !== 'revise') focusHeading()
  }
}

// ---------- Action items ----------
const updating = ref([])
async function updateItem(item, status) {
  if (auth.isOffline) return
  updating.value = [...updating.value, item.id]
  try {
    await updateMinutesItem(minutes.value.id, item.id, status)
    toast.success(`“${item.title}” is now ${status.replace('_', ' ')}.`)
  } catch (err) {
    toast.error(err.message)
  } finally {
    updating.value = updating.value.filter((id) => id !== item.id)
    await detail.refresh()
  }
}

// ---------- Revision history ----------
const revisionView = reactive({ open: false, loading: false, data: null, error: '' })
async function openRevision(revision) {
  Object.assign(revisionView, { open: true, loading: true, data: null, error: '' })
  try {
    revisionView.data = (await pageData.loadMinutesRevision(props.meeting, minutes.value.id, revision)).data
  } catch (err) {
    revisionView.error = err.message
  } finally {
    revisionView.loading = false
  }
}

// ---------- Documents ----------
const fileInput = ref(null)
const uploading = ref(false)
const documents = computed(() => entry.value?.files ?? [])
async function onDocumentChosen(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file || !canManage.value) return
  uploading.value = true
  try {
    await uploadMinutesDocument(props.meeting.id, selectedDate.value, file)
    toast.success(`Uploaded ${file.name} as the minutes of ${minutesDateLabel(selectedDate.value)}.`)
  } catch (err) {
    const fieldError = Object.values(err?.errors ?? {})[0]
    toast.error(fieldError ?? err.message)
  } finally {
    uploading.value = false
    await overview.refresh()
  }
}
async function removeDocument(file) {
  if (auth.isOffline || !file.canDelete) return
  const ok = await confirm.ask({
    title: `Remove ${file.name}?`,
    message: 'It’s removed for everyone. This can’t be undone.',
    confirmLabel: 'Remove',
    cancelLabel: 'Keep it',
    tone: 'danger',
  })
  if (!ok) return
  try {
    await deleteMeetingAttachment(file.id)
    toast.success(`Removed ${file.name}.`)
  } catch (err) {
    toast.error(err.message)
  }
  await overview.refresh()
  focusHeading()
}
</script>

<template>
  <section class="minutes" :aria-labelledby="headingId">
    <div class="minutes__header">
      <h3 :id="headingId" class="minutes__title" tabindex="-1">Minutes of Meeting</h3>
      <div v-if="dates.length > 1" class="minutes__picker">
        <label class="visually-hidden" :for="pickerId">Meeting date</label>
        <select :id="pickerId" v-model="selectedDate" class="form-control minutes__select">
          <option v-for="item in dates" :key="item.date" :value="item.date">{{ dateOptionLabel(item, today) }}</option>
        </select>
      </div>
      <p v-else-if="entry" class="minutes__single-date">{{ minutesDateLabel(entry.date) }}</p>
    </div>

    <OfflineNote v-if="syncNote && overview.status.value === 'success'" :text="syncNote" />

    <div v-if="overview.status.value === 'idle' || overview.status.value === 'loading'" aria-busy="true" aria-label="Loading minutes">
      <span class="skeleton" style="display: block; height: 52px; border-radius: 8px" />
    </div>
    <StateMessage
      v-else-if="overviewProblem"
      compact
      :icon="overviewProblem.icon"
      :title="overviewProblem.title"
      :description="overviewProblem.description"
    />
    <StateMessage
      v-else-if="overview.status.value === 'error'"
      variant="error"
      compact
      title="Couldn’t load the minutes"
      :description="overview.error.value?.message"
      retryable
      @retry="overview.reload()"
    />
    <p v-else-if="!dates.length" class="minutes__empty">This meeting hasn’t met yet, so there are no minutes.</p>

    <template v-else-if="entry">
      <!-- Written minutes -->
      <div v-if="loadingDetail" aria-busy="true" aria-label="Loading these minutes">
        <span class="skeleton" style="display: block; height: 120px; border-radius: 8px" />
      </div>
      <StateMessage
        v-else-if="detailProblem"
        compact
        :icon="detailProblem.icon"
        :title="detailProblem.title"
        :description="detailProblem.description"
      />
      <StateMessage
        v-else-if="detailKey && detail.status.value === 'error'"
        variant="error"
        compact
        title="Couldn’t load these minutes"
        :description="detail.error.value?.message"
        retryable
        @retry="detail.reload()"
      />
      <div v-else-if="minutes" class="minutes__body">
        <div class="minutes__status">
          <BaseBadge :tone="statusMeta.tone">{{ statusMeta.label }}</BaseBadge>
          <span v-if="minutes.revision" class="minutes__meta">
            Revision {{ minutes.revision }}
            <template v-if="minutes.published"> · published {{ formatDateTime(minutes.published.publishedAt) }} by {{ nameOf(minutes.published.publishedBy) }}</template>
          </span>
          <span v-else class="minutes__meta">Not published yet · last saved by {{ nameOf(minutes.updatedBy) }}, {{ formatDateTime(minutes.updatedAt) }}</span>
        </div>
        <div v-if="minutes.revisionInProgress && minutes.draft" class="minutes__banner" role="status">
          <AppIcon name="pencil" :size="14" />
          A revision is in progress (last saved by {{ nameOf(minutes.updatedBy) }}). The published version below stays until it’s published.
        </div>
        <div v-if="minutes.status === 'archived'" class="minutes__banner" role="status">
          <AppIcon name="lock" :size="14" />
          Archived {{ formatDateTime(minutes.archivedAt) }} by {{ nameOf(minutes.archivedBy) }}: read-only.
        </div>

        <div class="minutes__actions">
          <button v-if="permissions.canEdit" type="button" class="btn btn--secondary btn--sm" :disabled="acting" @click="editDraft">
            <AppIcon name="pencil" :size="14" />
            {{ minutes.published ? 'Continue revision' : 'Edit draft' }}
          </button>
          <button v-if="permissions.canPublish" type="button" class="btn btn--primary btn--sm" :disabled="acting" @click="act('publish')">
            {{ minutes.published ? 'Publish revision' : 'Publish' }}
          </button>
          <button v-if="permissions.canRevise" type="button" class="btn btn--secondary btn--sm" :disabled="acting" @click="act('revise')">
            <AppIcon name="pencil" :size="14" />
            Start revision
          </button>
          <button v-if="permissions.canDiscard" type="button" class="btn btn--ghost btn--sm" :disabled="acting" @click="act('discard')">Discard revision</button>
          <button v-if="permissions.canDelete" type="button" class="btn btn--ghost btn--sm" :disabled="acting" @click="act('discard')">Delete draft</button>
          <button v-if="permissions.canArchive" type="button" class="btn btn--ghost btn--sm" :disabled="acting" @click="act('archive')">Archive</button>
          <span v-if="!auth.isOffline" class="minutes__exports">
            <template v-if="minutes.published">
              <a class="btn btn--ghost btn--sm" :href="minutesExportUrl(minutes.id, 'pdf')" download>
                <AppIcon name="file" :size="14" />
                PDF
              </a>
              <a class="btn btn--ghost btn--sm" :href="minutesExportUrl(minutes.id, 'docx')" download>
                <AppIcon name="file" :size="14" />
                Word
              </a>
            </template>
            <a v-if="permissions.canExportDraft" class="btn btn--ghost btn--sm" :href="minutesExportUrl(minutes.id, 'pdf', { draft: true })" download>
              Draft PDF
            </a>
          </span>
        </div>

        <p v-if="inApp && minutes.published && !auth.isOffline" class="minutes__note">{{ FILES_UNAVAILABLE_MESSAGE }}</p>
        <p v-if="showingDraftOnly" class="minutes__note">Draft: only the people who can write these minutes see it until it’s published.</p>
        <MinutesView
          v-if="shownContent"
          :content="shownContent"
          :users-by-id="workspace.usersById"
          :project-key="project.key"
          :progress="minutes.published ? minutes.items : []"
          :tasks="minutes.tasks"
          :decision-numbers="minutes.published ? (minutes.decisionNumbers ?? []) : []"
          :updating="updating"
          @update-item="updateItem"
        />

        <details v-if="minutes.revisions.length" class="minutes__history">
          <summary>Revision history ({{ minutes.revisions.length }})</summary>
          <ul>
            <li v-for="revision in minutes.revisions" :key="revision.revision">
              <button type="button" class="link-btn" @click="openRevision(revision.revision)">Revision {{ revision.revision }}</button>
              — published {{ formatDateTime(revision.publishedAt) }} by {{ nameOf(revision.publishedBy) }}
            </li>
          </ul>
        </details>
      </div>

      <!-- No written minutes for this date -->
      <div v-else class="minutes__none">
        <p class="minutes__empty">
          No minutes for {{ minutesDateLabel(entry.date) }} yet.
          <template v-if="!canWrite && !documents.length">They’ll be here once they’re published.</template>
        </p>
        <button v-if="canWrite" type="button" class="btn btn--primary btn--sm" @click="startNew">
          <AppIcon name="pencil" :size="14" />
          Write minutes
        </button>
      </div>

      <!-- Uploaded documents for this date -->
      <div v-if="documents.length || canManage" class="minutes__documents">
        <h4 class="minutes__subtitle">Documents</h4>
        <ul v-if="documents.length" class="minutes__files">
          <li v-for="file in documents" :key="file.id" class="minutes__file">
            <AppIcon name="file" :size="16" />
            <span class="minutes__file-name" :title="file.name">{{ file.name }}</span>
            <span class="minutes__meta">{{ describeFile(file) }} · {{ nameOf(file.uploadedById) }} · {{ formatDateTime(file.createdAt) }}</span>
            <a v-if="file.preview === 'pdf' && file.url" class="btn btn--ghost btn--sm" :href="file.url" target="_blank" rel="noopener">
              Preview<span class="visually-hidden"> {{ file.name }} (opens in a new tab)</span>
            </a>
            <a v-if="file.downloadUrl" class="btn btn--ghost btn--sm" :href="file.downloadUrl" :download="file.name">
              Download<span class="visually-hidden"> {{ file.name }}</span>
            </a>
            <button v-if="file.canDelete" type="button" class="icon-btn" :aria-label="`Remove ${file.name}`" @click="removeDocument(file)">
              <AppIcon name="trash" :size="16" />
            </button>
          </li>
        </ul>
        <template v-if="canManage">
          <input
            ref="fileInput"
            class="visually-hidden"
            type="file"
            accept=".pdf,.docx,.txt"
            tabindex="-1"
            aria-hidden="true"
            @change="onDocumentChosen"
          />
          <button type="button" class="btn btn--ghost btn--sm" :disabled="uploading" @click="fileInput?.click()">
            <AppIcon name="paperclip" :size="14" />
            {{ uploading ? 'Uploading…' : 'Upload minutes document' }}
          </button>
          <p class="minutes__hint">PDF, Word (.docx) or text, up to 10 MB. Old .doc files: save them as .docx or PDF first.</p>
        </template>
      </div>
    </template>

    <MinutesEditor
      ref="editorRef"
      :open="editor.open"
      :mode="editor.mode"
      :initial="editor.initial"
      :project="project"
      :members="members"
      :users-by-id="workspace.usersById"
      :tasks="minutes?.tasks ?? {}"
      :current-user-id="auth.user?.id ?? null"
      :can-publish="canManage"
      :can-create-tasks="canCreateTasks"
      :busy="editor.busy"
      :server-errors="editor.errors"
      :published-item-ids="(minutes?.published?.content.actionItems ?? []).map((item) => item.id)"
      @save="onSave"
      @publish="onPublish"
      @close="onEditorClose"
    />

    <BaseDialog :open="revisionView.open" :title="revisionView.data ? `Revision ${revisionView.data.revision}` : 'Revision'" size="lg" @close="revisionView.open = false">
      <div v-if="revisionView.loading" class="skeleton" style="height: 160px; border-radius: 8px" />
      <StateMessage v-else-if="revisionView.error" variant="error" compact title="Couldn’t load this revision" :description="revisionView.error" />
      <template v-else-if="revisionView.data">
        <p class="minutes__meta">Published {{ formatDateTime(revisionView.data.publishedAt) }} by {{ nameOf(revisionView.data.publishedBy) }}</p>
        <MinutesView
          :content="revisionView.data.content"
          :users-by-id="workspace.usersById"
          :project-key="project.key"
          :tasks="minutes?.tasks ?? {}"
          heading-tag="h3"
        />
      </template>
      <template #footer>
        <template v-if="revisionView.data && minutes">
          <a class="btn btn--secondary" :href="minutesExportUrl(minutes.id, 'pdf', { revision: revisionView.data.revision })" download>PDF</a>
          <a class="btn btn--secondary" :href="minutesExportUrl(minutes.id, 'docx', { revision: revisionView.data.revision })" download>Word</a>
        </template>
        <button type="button" class="btn btn--primary" @click="revisionView.open = false">Close</button>
      </template>
    </BaseDialog>
  </section>
</template>

<style scoped>
.minutes {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
  font-size: var(--text-sm);
}

.minutes__header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.minutes__title {
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.minutes__select {
  min-height: 34px;
  padding: 4px 10px;
  font-size: var(--text-sm);
}

.minutes__single-date,
.minutes__meta,
.minutes__hint,
.minutes__note {
  color: var(--color-text-muted);
}

.minutes__meta,
.minutes__hint {
  font-size: var(--text-xs);
}

.minutes__empty {
  color: var(--color-text-muted);
}

.minutes__body,
.minutes__none,
.minutes__documents {
  display: grid;
  gap: var(--space-3);
  min-width: 0;
}

.minutes__none {
  justify-items: start;
}

.minutes__status {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.minutes__banner {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  background: var(--color-primary-50);
  color: var(--color-text-secondary);
}

.minutes__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.minutes__exports {
  display: inline-flex;
  flex-wrap: wrap;
  gap: var(--space-1);
  margin-left: auto;
}

.minutes__history summary {
  color: var(--color-text-secondary);
  font-weight: var(--weight-medium);
  cursor: pointer;
}

.minutes__history ul {
  display: grid;
  gap: var(--space-1);
  margin: var(--space-2) 0 0;
  padding-left: var(--space-4);
}

.minutes__subtitle {
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.02em;
  text-transform: uppercase;
}

.minutes__files {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.minutes__file {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-2);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.minutes__file-name {
  flex: 1 1 160px;
  min-width: 0;
  overflow: hidden;
  font-weight: var(--weight-medium);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.link-btn {
  padding: 0;
  border: 0;
  background: none;
  color: var(--color-link);
  font: inherit;
  font-weight: var(--weight-medium);
  text-decoration: underline;
  cursor: pointer;
}

@media (max-width: 559px) {
  .minutes__exports {
    margin-left: 0;
  }
}
</style>
