<script setup>
/*
 * "Attachments" on an opened meeting: the files kept with it (screenshots, specs, reports, slides, test
 * evidence), grouped by the day they were attached, with a name search and a type filter.
 *
 * Who may do what comes from the API (canUpload, and canDelete on each file), which checks it again on
 * every request: anyone who sees the meeting views and downloads; people who take part in it (or
 * schedule meetings) attach; the uploader, the organizer or whoever schedules meetings removes. A
 * cancelled meeting's files stay, read-only.
 *
 * Attaching: drag files onto the drop area or choose them. Each file is checked here first (type, size,
 * name, the same file twice, the 20 per meeting; the API checks again, and also that the bytes match the
 * type), then sent on its own, one after the other, so each shows queued / attaching / failed and can be
 * cancelled. Leaving the page while files are still being attached asks first (and closing the meeting
 * says which files weren't attached); a file dropped beside the drop area is ignored rather than opened
 * in place of DevFlow. Progress is announced to screen readers in a status region that is always there.
 *
 * Images open in DevFlow's viewer, PDFs in the browser's own (a new tab), everything else is downloaded.
 * In the Android app files can't be opened yet (nativeApp.js), so it shows one note instead of thumbnails,
 * Preview and Download. Updates live ("meeting.attachments" for this meeting). Not shown in demo mode
 * (the parent decides).
 *
 * Android app (Step 1A): the list is kept on the phone as metadata only (name, type, size, who attached
 * it and when; no link to any file). Offline it's shown read-only with when it was saved on this phone
 * (a local copy, never synced back): nothing can be opened, downloaded, attached or removed.
 */
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import OfflineNote from '@/components/meetings/OfflineNote.vue'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { offlineProblemOf, syncNoteOf, useMeetingsPageData, useSavedAsyncData } from '@/composables/useMeetingsPageData.js'
import { FILES_UNAVAILABLE_MESSAGE } from '@/platform/nativeApp.js'
import { isAndroidShell } from '@/platform/platform.js'
import {
  announceMeetingAttachments,
  deleteMeetingAttachment,
  uploadMeetingAttachment,
} from '@/services/meetingService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useConfirmStore } from '@/stores/confirmStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { formatDateTime, formatTime } from '@/utils/dates.js'
import { formatFileSize } from '@/utils/evidence.js'
import {
  FILE_KINDS,
  MEETING_FILE_ACCEPT,
  MEETING_FILE_MAX_MB,
  MEETING_FILES_MAX,
  MEETING_FILES_PER_UPLOAD,
  describeFile,
  fileKind,
  filterAttachments,
  groupByDay,
  kindOptions,
  meetingFileHint,
  planUpload,
  uploadError,
} from '@/utils/meetingAttachments.js'

const props = defineProps({
  meeting: { type: Object, required: true },
  project: { type: Object, required: true },
})

const workspace = useWorkspaceStore()
const confirm = useConfirmStore()
const toast = useToastStore()
const inApp = isAndroidShell()
const auth = useAuthStore()
const pageData = useMeetingsPageData()

const data = useSavedAsyncData(
  () => props.meeting.id,
  () => pageData.loadAttachments(props.meeting),
)
const attachments = computed(() => (Array.isArray(data.data.value?.attachments) ? data.data.value.attachments : []))
const fromPhone = computed(() => Boolean(data.saved.value?.fromCache))
const maxFiles = computed(() => data.data.value?.maxPerMeeting ?? MEETING_FILES_MAX)
const maxPerUpload = computed(() => data.data.value?.maxPerUpload ?? MEETING_FILES_PER_UPLOAD)
const hint = computed(() => meetingFileHint(data.data.value?.maxFileMb ?? MEETING_FILE_MAX_MB, maxPerUpload.value))
const canUpload = computed(() => Boolean(data.data.value?.canUpload) && !props.meeting.cancelledAt && !auth.isOffline)
const isLoading = computed(() => data.status.value === 'idle' || data.status.value === 'loading')
/** Loaded, not cancelled, and this person can't attach: say so (a viewer, or someone not invited). */
const readOnly = computed(
  () => data.status.value === 'success' && !canUpload.value && !props.meeting.cancelledAt && !fromPhone.value,
)
const headingId = computed(() => `attachments-${props.meeting.id}`)
const inputId = computed(() => `attachments-input-${props.meeting.id}`)

useLiveEvents((event) => {
  if (event.type === 'resync') data.refreshSoon()
  if (event.type === 'meeting.attachments' && event.data?.meetingId === props.meeting.id) data.refreshSoon()
})

// ---------- The phone's copy (Android app): metadata only ----------
const syncNote = computed(() =>
  syncNoteOf(
    data.saved.value,
    'Offline: file details only (name, size, who attached them). Files can’t be opened, downloaded, attached or removed offline.',
  ),
)
const offlineProblem = computed(() =>
  data.status.value === 'error'
    ? offlineProblemOf(data.error.value, 'This meeting’s attachments haven’t been saved on this phone yet. Open the meeting once while online.')
    : null,
)
// Back online (or offline again): read again, from the server or the phone.
watch(
  () => auth.isOffline,
  () => data.refresh(),
)

// ---------- Search and type filter ----------
const filters = reactive({ query: '', kind: '' })
const kinds = computed(() => kindOptions(attachments.value))
// A kind whose last file went: back to all types, rather than "No files match" with no way to see why.
watch(kinds, (options) => {
  if (filters.kind && !options.some((option) => option.value === filters.kind)) filters.kind = ''
})
const shown = computed(() => filterAttachments(attachments.value, filters))
const groups = computed(() => groupByDay(shown.value))
function clearFilters() {
  filters.query = ''
  filters.kind = ''
}

const person = (id) => (id ? workspace.usersById[id] ?? null : null)

// ---------- Screen reader announcements (a status region that's always rendered) ----------
const announcement = ref('')
function announce(message) {
  announcement.value = ''
  nextTick(() => {
    announcement.value = message
  })
}

// ---------- Attaching: a queue, one file per request ----------
let nextQueueId = 0
/** { id, file, name, size, status: 'queued' | 'uploading' | 'failed', error, controller } */
const queue = ref([])
const notices = ref([])
const fileInput = ref(null)
const dragDepth = ref(0)
let running = false
let unmounted = false
/** Files attached in this run of the queue, announced together once it's done (one notification). */
let attachedIds = []

const waiting = computed(() => queue.value.filter((item) => item.status === 'queued' || item.status === 'uploading'))

function addFiles(fileList) {
  if (auth.isOffline) return
  const files = [...(fileList ?? [])]
  if (!files.length || !canUpload.value) return
  const { accepted, problems } = planUpload(files, attachments.value, queue.value, {
    maxPerMeeting: maxFiles.value,
    maxPerUpload: maxPerUpload.value,
  })
  notices.value = problems
  for (const file of accepted) {
    queue.value.push({ id: ++nextQueueId, file, name: file.name, size: file.size, status: 'queued', error: '', controller: null })
  }
  runQueue()
}

function onChosen(event) {
  addFiles(event.target.files)
  event.target.value = '' // choosing the same file again fires change again
}

function onDragEnter(event) {
  if (!canUpload.value || !event.dataTransfer?.types?.includes('Files')) return
  dragDepth.value += 1
}
function onDragLeave() {
  dragDepth.value = Math.max(0, dragDepth.value - 1)
}
function onDrop(event) {
  dragDepth.value = 0
  addFiles(event.dataTransfer?.files)
}

async function runQueue() {
  if (running) return
  running = true
  let attached = 0
  try {
    for (let item = nextQueued(); item && !unmounted; item = nextQueued()) {
      item.status = 'uploading'
      item.controller = new AbortController()
      try {
        const before = new Set(attachments.value.map((attachment) => attachment.id))
        const result = await uploadMeetingAttachment(props.meeting.id, item.file, { signal: item.controller.signal })
        attached += 1
        // The new ones in the list (the server announces only the signed-in user's own).
        attachedIds.push(...(result?.attachments ?? []).map((attachment) => attachment.id).filter((id) => !before.has(id)))
        // The list as the server has it now: the file is listed as soon as it leaves the queue.
        if (result?.attachments && !unmounted) data.data.value = result
        queue.value = queue.value.filter((other) => other.id !== item.id)
        announce(`${item.name} attached.`)
      } catch (err) {
        if (err?.name === 'AbortError') {
          queue.value = queue.value.filter((other) => other.id !== item.id)
          announce(`${item.name} cancelled.`)
          if (focusAfterCancel) {
            focusAfterCancel = false
            restoreQueueFocus()
          }
        } else {
          item.status = 'failed'
          item.error = uploadError(err)
          announce(`${item.name} wasn’t attached: ${item.error}`)
        }
      } finally {
        item.controller = null
      }
    }
  } finally {
    running = false
  }
  announceAttached()
  if (attached && !unmounted) {
    toast.success(`Attached ${attached === 1 ? 'a file' : `${attached} files`} to “${props.meeting.title}”.`)
    data.refresh() // also wins over a refresh started before the last upload
  }
}

/** One notification to the people invited for the files just attached (best effort: they're attached either way). */
function announceAttached() {
  if (!attachedIds.length) return
  const ids = attachedIds
  attachedIds = []
  announceMeetingAttachments(props.meeting.id, ids).catch(() => {})
}

function nextQueued() {
  // The array holds reactive proxies: change items through them so the list updates.
  return queue.value.find((item) => item.status === 'queued')
}

let focusAfterCancel = false

/** Its row is gone: focus the next row's button, or the heading when the queue is empty. */
async function restoreQueueFocus() {
  await nextTick()
  const next = document.querySelector(`[data-queue-for="${CSS.escape(props.meeting.id)}"] [data-queue-close]`)
  ;(next ?? document.getElementById(headingId.value))?.focus()
}

function cancelItem(item) {
  if (item.status === 'uploading') {
    focusAfterCancel = true
    item.controller?.abort()
    return
  }
  queue.value = queue.value.filter((other) => other.id !== item.id)
  restoreQueueFocus()
}

async function retryItem(item) {
  item.status = 'queued'
  item.error = ''
  runQueue()
  // "Try again" goes away with the failure: keep the focus on this file's row.
  await nextTick()
  document.querySelector(`[data-queue-close="${item.id}"]`)?.focus()
}

function cancelAll() {
  queue.value.filter((item) => item.status === 'queued').forEach(cancelItem)
  queue.value.find((item) => item.status === 'uploading')?.controller?.abort()
}

// ---------- Leaving while files are being attached ----------
onBeforeRouteLeave(async () => {
  if (!waiting.value.length) return true
  return confirm.ask({
    title: 'Files are still being attached',
    message: `If you leave now, ${waiting.value.length === 1 ? '1 file isn’t' : `${waiting.value.length} files aren’t`} attached to “${props.meeting.title}”.`,
    confirmLabel: 'Leave',
    cancelLabel: 'Stay',
    tone: 'danger',
  })
})

function onBeforeUnload(event) {
  if (!waiting.value.length) return
  event.preventDefault()
  event.returnValue = ''
}

/** A file dropped beside the drop area would replace DevFlow with the file: ignore it instead. */
function ignoreStrayDrop(event) {
  if (!event.dataTransfer?.types?.includes('Files') || event.target?.closest?.('.dropzone')) return
  event.preventDefault()
  event.dataTransfer.dropEffect = 'none'
}

onMounted(() => {
  window.addEventListener('beforeunload', onBeforeUnload)
  window.addEventListener('dragover', ignoreStrayDrop)
  window.addEventListener('drop', ignoreStrayDrop)
})

onBeforeUnmount(() => {
  unmounted = true
  window.removeEventListener('beforeunload', onBeforeUnload)
  window.removeEventListener('dragover', ignoreStrayDrop)
  window.removeEventListener('drop', ignoreStrayDrop)
  const unfinished = waiting.value.length
  queue.value.forEach((item) => item.controller?.abort())
  announceAttached()
  if (unfinished) {
    toast.info(
      `${unfinished === 1 ? '1 file wasn’t' : `${unfinished} files weren’t`} attached to “${props.meeting.title}”, because it was closed before they finished.`,
    )
  }
})

// ---------- Preview, download, remove ----------
const previewing = ref(null)
// Removed meanwhile (here or by someone else): close its viewer rather than show a broken image.
watch(attachments, (list) => {
  if (previewing.value && !list.some((attachment) => attachment.id === previewing.value.id)) previewing.value = null
})

function openPreview(attachment) {
  if (inApp || fromPhone.value) {
    toast.info(FILES_UNAVAILABLE_MESSAGE)
    return
  }
  previewing.value = attachment
}

const removing = ref([])
async function remove(attachment) {
  if (auth.isOffline || !attachment.canDelete || removing.value.includes(attachment.id)) return
  const ok = await confirm.ask({
    title: `Remove ${attachment.name}?`,
    message: `It’s removed from “${props.meeting.title}” for everyone. This can’t be undone.`,
    confirmLabel: 'Remove',
    cancelLabel: 'Keep it',
    tone: 'danger',
  })
  if (!ok) return
  removing.value = [...removing.value, attachment.id]
  let removed = false
  try {
    await deleteMeetingAttachment(attachment.id)
    removed = true
    toast.success(`Removed ${attachment.name}.`)
  } catch (err) {
    toast.error(err.message)
  } finally {
    removing.value = removing.value.filter((id) => id !== attachment.id)
  }
  await data.refresh()
  if (!removed) return
  await nextTick()
  // Its buttons are gone: keep the focus in the section.
  document.getElementById(headingId.value)?.focus()
}
</script>

<template>
  <section class="attachments" :aria-labelledby="headingId" :data-queue-for="meeting.id">
    <p class="visually-hidden" role="status" aria-live="polite">{{ announcement }}</p>
    <div class="attachments__header">
      <h3 :id="headingId" class="attachments__title" tabindex="-1">
        Attachments
        <span v-if="attachments.length" class="attachments__count">({{ attachments.length }})</span>
      </h3>
      <p v-if="attachments.length" class="attachments__limit">{{ attachments.length }} of {{ maxFiles }} files</p>
    </div>

    <OfflineNote v-if="syncNote && data.status.value === 'success'" :text="syncNote" />

    <!-- Attaching -->
    <div
      v-if="canUpload"
      class="dropzone"
      :class="{ 'is-over': dragDepth > 0 }"
      @dragenter.prevent="onDragEnter"
      @dragover.prevent
      @dragleave="onDragLeave"
      @drop.prevent="onDrop"
    >
      <AppIcon name="paperclip" :size="18" class="dropzone__icon" />
      <div class="dropzone__text">
        <p>
          Drag files here, or
          <button type="button" class="link-btn" :disabled="attachments.length + waiting.length >= maxFiles" @click="fileInput?.click()">
            choose files
          </button>
        </p>
        <p class="dropzone__hint">{{ hint }}</p>
      </div>
      <input
        :id="inputId"
        ref="fileInput"
        class="visually-hidden"
        type="file"
        multiple
        :accept="MEETING_FILE_ACCEPT"
        tabindex="-1"
        aria-hidden="true"
        @change="onChosen"
      />
    </div>
    <p v-else-if="meeting.cancelledAt && attachments.length" class="attachments__note">
      This meeting was cancelled, so its files can be opened but not added or removed.
    </p>
    <p v-else-if="readOnly && attachments.length" class="attachments__note">
      You can open and download these files. The people taking part in this meeting add them.
    </p>
    <p v-if="inApp && attachments.length && !fromPhone" class="attachments__note">{{ FILES_UNAVAILABLE_MESSAGE }}</p>

    <div v-if="notices.length" class="form-alert attachments__notice" role="alert">
      <AppIcon name="alert" :size="16" />
      <ul>
        <li v-for="(notice, index) in notices" :key="index">{{ notice }}</li>
      </ul>
      <button type="button" class="icon-btn" aria-label="Dismiss" @click="notices = []">
        <AppIcon name="close" :size="14" />
      </button>
    </div>

    <!-- The upload queue -->
    <div v-if="queue.length" class="queue">
      <div class="queue__header">
        <p class="queue__title">
          {{ waiting.length ? `Attaching ${waiting.length} ${waiting.length === 1 ? 'file' : 'files'}…` : 'Not attached' }}
        </p>
        <button v-if="waiting.length > 1" type="button" class="btn btn--ghost btn--sm" @click="cancelAll">Cancel all</button>
      </div>
      <ul class="queue__list">
        <li v-for="item in queue" :key="item.id" class="queue__item" :class="`is-${item.status}`">
          <AppIcon :name="item.status === 'failed' ? 'alert' : item.status === 'uploading' ? 'refresh' : 'clock'" :size="14" class="queue__status-icon" />
          <div class="queue__main">
            <p class="queue__name">{{ item.name }}</p>
            <p class="queue__meta">
              {{ formatFileSize(item.size) }} ·
              <span v-if="item.status === 'queued'">Waiting</span>
              <span v-else-if="item.status === 'uploading'">Attaching…</span>
              <span v-else class="queue__error">{{ item.error }}</span>
            </p>
            <span v-if="item.status === 'uploading'" class="queue__bar" aria-hidden="true"><span /></span>
          </div>
          <button v-if="item.status === 'failed'" type="button" class="btn btn--ghost btn--sm" @click="retryItem(item)">Try again</button>
          <button
            type="button"
            class="icon-btn"
            :data-queue-close="item.id"
            :aria-label="item.status === 'failed' ? `Dismiss ${item.name}` : `Cancel ${item.name}`"
            :title="item.status === 'failed' ? 'Dismiss' : 'Cancel'"
            @click="cancelItem(item)"
          >
            <AppIcon name="close" :size="14" />
          </button>
        </li>
      </ul>
    </div>

    <!-- The files -->
    <div v-if="isLoading" class="attachments__groups" aria-busy="true" aria-label="Loading attachments">
      <span v-for="n in 2" :key="n" class="skeleton" style="height: 52px; border-radius: 8px" />
    </div>
    <StateMessage
      v-else-if="offlineProblem"
      compact
      :icon="offlineProblem.icon"
      :title="offlineProblem.title"
      :description="offlineProblem.description"
    />
    <StateMessage
      v-else-if="data.status.value === 'error'"
      variant="error"
      compact
      title="Couldn’t load the attachments"
      :description="data.error.value?.message"
      retryable
      @retry="data.reload()"
    />
    <p v-else-if="!attachments.length" class="attachments__empty">
      No files attached yet.
      <template v-if="canUpload">Add the specs, screenshots or reports this meeting needs, so they’re in one place.</template>
    </p>
    <template v-else>
      <div class="attachments__filters">
        <label class="visually-hidden" :for="`${inputId}-search`">Search attachments by name</label>
        <input
          :id="`${inputId}-search`"
          v-model="filters.query"
          type="search"
          class="form-control attachments__search"
          placeholder="Search files"
          autocomplete="off"
        />
        <template v-if="kinds.length > 1">
          <label class="visually-hidden" :for="`${inputId}-kind`">File type</label>
          <select :id="`${inputId}-kind`" v-model="filters.kind" class="form-control attachments__kind">
            <option value="">All types</option>
            <option v-for="option in kinds" :key="option.value" :value="option.value">{{ option.label }}</option>
          </select>
        </template>
      </div>

      <p v-if="!shown.length" class="attachments__empty">
        No files match.
        <button type="button" class="link-btn" @click="clearFilters">Clear filters</button>
      </p>
      <div v-else class="attachments__groups">
        <div v-for="group in groups" :key="group.key" class="attachments__group">
          <h4 class="attachments__group-title">{{ group.label }}</h4>
          <ul class="attachments__list">
            <li v-for="attachment in group.items" :key="attachment.id" class="attachment">
              <button
                v-if="attachment.preview === 'image' && !inApp"
                type="button"
                class="attachment__thumb"
                :aria-label="`Preview ${attachment.name}`"
                @click="openPreview(attachment)"
              >
                <img :src="attachment.url" alt="" loading="lazy" />
              </button>
              <span v-else class="attachment__icon" :class="`is-${fileKind(attachment.name)}`">
                <AppIcon :name="FILE_KINDS[fileKind(attachment.name)].icon" :size="18" />
                <span class="attachment__ext">{{ (attachment.extension || '').toUpperCase().slice(0, 4) }}</span>
              </span>

              <div class="attachment__main">
                <p class="attachment__name" :title="attachment.name">{{ attachment.name }}</p>
                <p class="attachment__meta">
                  {{ FILE_KINDS[fileKind(attachment.name)].label }} · {{ describeFile(attachment) }} ·
                  {{ person(attachment.uploadedById)?.name ?? 'Someone' }} ·
                  <time :datetime="attachment.createdAt" :title="formatDateTime(attachment.createdAt)">
                    {{ formatTime(attachment.createdAt) }}
                  </time>
                </p>
              </div>

              <div class="attachment__actions">
                <template v-if="!inApp">
                  <button
                    v-if="attachment.preview === 'image'"
                    type="button"
                    class="btn btn--ghost btn--sm"
                    @click="openPreview(attachment)"
                  >
                    Preview<span class="visually-hidden"> {{ attachment.name }}</span>
                  </button>
                  <a v-else-if="attachment.preview === 'pdf'" class="btn btn--ghost btn--sm" :href="attachment.url" target="_blank" rel="noopener">
                    Preview<span class="visually-hidden"> {{ attachment.name }} (opens in a new tab)</span>
                  </a>
                  <a class="btn btn--ghost btn--sm" :href="attachment.downloadUrl" :download="attachment.name">
                    Download<span class="visually-hidden"> {{ attachment.name }}</span>
                  </a>
                </template>
                <button
                  v-if="attachment.canDelete"
                  type="button"
                  class="icon-btn attachment__remove"
                  :aria-label="`Remove ${attachment.name}`"
                  title="Remove from this meeting"
                  :disabled="removing.includes(attachment.id)"
                  @click="remove(attachment)"
                >
                  <AppIcon name="trash" :size="16" />
                </button>
              </div>
            </li>
          </ul>
        </div>
      </div>
    </template>

    <BaseDialog :open="Boolean(previewing)" :title="previewing?.name ?? 'Preview'" size="lg" @close="previewing = null">
      <div v-if="previewing" class="preview">
        <img :src="previewing.url" :alt="previewing.name" class="preview__image" />
      </div>
      <template #footer>
        <template v-if="previewing">
          <a class="btn btn--secondary" :href="previewing.url" target="_blank" rel="noopener">
            <AppIcon name="external-link" :size="14" />
            Open in a new tab
          </a>
          <a class="btn btn--primary" :href="previewing.downloadUrl" :download="previewing.name">Download</a>
        </template>
      </template>
    </BaseDialog>
  </section>
</template>

<style scoped>
.attachments {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
  font-size: var(--text-sm);
}

.attachments__header {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-2);
}

.attachments__title {
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.attachments__count,
.attachments__limit {
  color: var(--color-text-muted);
  font-weight: var(--weight-regular);
}

.attachments__limit {
  font-size: var(--text-xs);
}

.attachments__empty,
.attachments__note {
  color: var(--color-text-muted);
}

.attachments__notice {
  align-items: flex-start;
  margin: 0;
}

.attachments__notice ul {
  flex: 1;
  margin: 0;
  padding: 0;
  list-style: none;
}

.dropzone {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3);
  border: 1px dashed var(--color-border-strong);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
  transition: border-color 0.15s, background-color 0.15s;
}

.dropzone.is-over {
  border-color: var(--color-primary-500);
  background: var(--color-primary-50);
}

.dropzone__icon {
  flex-shrink: 0;
  color: var(--color-text-muted);
}

.dropzone__text {
  display: grid;
  gap: 2px;
  min-width: 0;
}

.dropzone__hint {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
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

.link-btn:disabled {
  color: var(--color-text-muted);
  cursor: not-allowed;
}

.queue {
  display: grid;
  gap: var(--space-2);
}

.queue__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.queue__title {
  color: var(--color-text-secondary);
  font-weight: var(--weight-medium);
}

.queue__list,
.attachments__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.queue__item,
.attachment {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.queue__item.is-failed {
  border-color: var(--color-danger);
}

.queue__status-icon {
  flex-shrink: 0;
  color: var(--color-text-muted);
}

.queue__item.is-uploading .queue__status-icon {
  animation: spin 1s linear infinite;
}

.queue__item.is-failed .queue__status-icon,
.queue__error {
  color: var(--color-danger);
}

.queue__main,
.attachment__main {
  display: grid;
  flex: 1;
  gap: 2px;
  min-width: 0;
}

.queue__name,
.attachment__name {
  overflow: hidden;
  color: var(--color-text);
  font-weight: var(--weight-medium);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.queue__meta,
.attachment__meta {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  overflow-wrap: anywhere;
}

.queue__bar {
  position: relative;
  height: 3px;
  overflow: hidden;
  border-radius: 2px;
  background: var(--color-border);
}

.queue__bar span {
  position: absolute;
  inset: 0 auto 0 0;
  width: 40%;
  border-radius: 2px;
  background: var(--color-primary-500);
  animation: indeterminate 1.2s ease-in-out infinite;
}

@keyframes indeterminate {
  from {
    left: -40%;
  }
  to {
    left: 100%;
  }
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (prefers-reduced-motion: reduce) {
  .queue__bar span,
  .queue__item.is-uploading .queue__status-icon {
    animation: none;
  }
}

.attachments__filters {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.attachments__search {
  flex: 1 1 200px;
  min-width: 0;
}

.attachments__kind {
  flex: 0 1 180px;
}

.attachments__groups {
  display: grid;
  gap: var(--space-3);
}

.attachments__group-title {
  margin-bottom: var(--space-1);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.02em;
  text-transform: uppercase;
}

.attachment__thumb,
.attachment__icon {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  overflow: hidden;
  border-radius: var(--radius-sm);
}

.attachment__thumb {
  padding: 0;
  border: 1px solid var(--color-border);
  background: var(--color-bg-surface);
  cursor: zoom-in;
}

.attachment__thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.attachment__icon {
  position: relative;
  flex-direction: column;
  gap: 1px;
  background: var(--color-gray-100);
  color: var(--color-text-muted);
}

.attachment__ext {
  font-size: 9px;
  font-weight: var(--weight-semibold);
  letter-spacing: 0.02em;
}

.attachment__icon.is-pdf {
  color: var(--color-danger);
}

.attachment__icon.is-spreadsheet {
  color: var(--color-teal-700);
}

.attachment__icon.is-document {
  color: var(--color-primary-600);
}

.attachment__icon.is-presentation {
  color: var(--color-text-secondary);
}

.attachment__actions {
  display: flex;
  flex-shrink: 0;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-1);
}

.preview {
  display: flex;
  justify-content: center;
}

.preview__image {
  max-width: 100%;
  max-height: 70vh;
  object-fit: contain;
  border-radius: var(--radius-sm);
}

@media (max-width: 559px) {
  .attachment {
    flex-wrap: wrap;
  }

  .attachment__main {
    flex-basis: calc(100% - 56px);
  }

  .attachment__actions {
    width: 100%;
    justify-content: flex-start;
  }

  .attachment__remove {
    width: 44px;
    height: 44px;
    margin-left: auto;
  }
}
</style>
