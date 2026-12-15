<script setup>
/*
 * Meetings of one project: /meetings/:projectKey (/meetings opens the project selected in the top
 * bar); ?meeting=<id> highlights one (notifications and Team Chat link to it).
 *
 * Top: the project's call link with "Join call" and "Start call" (the video is in Google Meet,
 * Teams, Zoom or Jitsi; DevFlow announces calls but can't see who is in one). Below: the next two
 * weeks of meetings, by day, in your own time zone. Whoever may schedule meetings (meetings.manage)
 * schedules, edits and cancels them. Everything updates live; the Android app needs the server here.
 *
 * Views (?view=, online and outside demo mode): all meetings, mine (the ones I'm invited to), or one
 * kind: Daily Standups, Bug Reviews, Sprint Reviews. The opened meeting shows its kind's own section
 * (MeetingWorkflow) above its related tasks and issues, then its attached files (MeetingAttachments),
 * its Minutes of Meeting (MeetingMinutes; ?minutes=<date> opens a date's minutes) and its History
 * (MeetingHistory: what happened to it).
 *
 * Tabs (outside demo mode): Meetings, Past meetings (?tab=past; PastMeetings, each opening
 * the meeting with that day's minutes), the project's Decision Log (?tab=decisions; DecisionLog,
 * where ?decision=<number> highlights one) and, for whoever schedules meetings, its meeting templates
 * (?tab=templates; MeetingTemplates). A new meeting can start from a template, and a meeting can be
 * saved as one (MeetingFormDialog's template mode).
 *
 * Android app, offline (Step 1A, read-only): the upcoming meetings, a meeting's details, Past meetings,
 * the Decision Log and the templates as last kept on the phone (useMeetingsPageData), each with when it
 * was kept (OfflineNote); nothing can be scheduled, edited, cancelled, recorded or deleted. An opened
 * meeting's sections (workflow, related work, files as metadata only, minutes, the first page of its
 * history) show the phone's copy of each, read-only (Step 6). Never opened online: an empty state
 * says to open it once while online; kept 7 days ago or more: it says the copy is too old. A meeting
 * opened by link whose own details were never kept shows the list's summary of it, labelled as one.
 */
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import CallActions from '@/components/meetings/CallActions.vue'
import MeetingAgenda from '@/components/meetings/MeetingAgenda.vue'
import MeetingAttachments from '@/components/meetings/MeetingAttachments.vue'
import MeetingMinutes from '@/components/meetings/minutes/MeetingMinutes.vue'
import MeetingFormDialog from '@/components/meetings/MeetingFormDialog.vue'
import MeetingHistory from '@/components/meetings/MeetingHistory.vue'
import MeetingTemplates from '@/components/meetings/MeetingTemplates.vue'
import OfflineNote from '@/components/meetings/OfflineNote.vue'
import PastMeetings from '@/components/meetings/PastMeetings.vue'
import MeetingWorkItems from '@/components/meetings/MeetingWorkItems.vue'
import MeetingWorkflow from '@/components/meetings/workflows/MeetingWorkflow.vue'
import DecisionLog from '@/components/meetings/decisions/DecisionLog.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { MEETING_VIEWS, getMeetingTypeMeta } from '@/constants/meetingTypes.js'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { offlineProblemOf, savedWhen, syncNoteOf, useMeetingsPageData } from '@/composables/useMeetingsPageData.js'
import { cancelMeeting, createMeeting, updateMeeting } from '@/services/meetingService.js'
import {
  createMeetingTemplate,
  deleteMeetingTemplate,
  updateMeetingTemplate,
} from '@/services/meetingTemplateService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useConfirmStore } from '@/stores/confirmStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { IS_DEMO } from '@/demo/demoMode.js'
import { isSafeMeetingLink, meetingProvider } from '@/utils/meetingLink.js'
import { localTimeZone } from '@/utils/meetingValidation.js'
import { filterMeetings, meetingTypeOf } from '@/utils/meetingWorkflows.js'
import { templateFromMeeting } from '@/utils/meetingTemplates.js'
import {
  flattenOccurrences,
  formatDuration,
  formatMeetingDay,
  formatMeetingTime,
  groupByDay,
  invitedLabel,
  isLive,
  repeatLabel,
  zoneNote,
} from '@/utils/meetings.js'

const DAYS_SHOWN = 14
const DAY_MS = 24 * 60 * 60 * 1000

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const workspace = useWorkspaceStore()
const toast = useToastStore()
const confirm = useConfirmStore()
const viewerZone = localTimeZone()

// ---------- Project (from the URL) ----------
const project = computed(() => workspace.findProjectByKey(route.params.projectKey))
const isWorkspaceLoading = computed(() => workspace.status === 'idle' || workspace.status === 'loading')
const hasNoProjects = computed(() => workspace.status === 'ready' && workspace.projects.length === 0)
const projectNotFound = computed(
  () => workspace.status === 'ready' && Boolean(route.params.projectKey) && !project.value,
)

const perms = usePermissions(project)
const canManage = computed(() => perms.canIn(PROJECT_PERMISSIONS.MANAGE_MEETINGS))
/** Scheduling, editing, cancelling and templates need the server: never offline (read-only on the phone). */
const canChange = computed(() => canManage.value && !auth.isOffline)
const canSeeBugs = computed(() => perms.canIn(PROJECT_PERMISSIONS.VIEW_BUGS))
const canCreateTasks = computed(() => perms.canIn(PROJECT_PERMISSIONS.CREATE_TASKS))
/** "Related Tasks & Issues", the workflows and "Attachments" need the server (not in demo mode, nor offline). */
/** An opened meeting's sections (outside demo mode); offline, each shows the phone's copy, read-only (Step 1A). */
const showsWorkItems = computed(() => !IS_DEMO)
const canEditSettings = computed(() => perms.canIn(PROJECT_PERMISSIONS.MANAGE_PROJECT_SETTINGS))
const callLink = computed(() => (isSafeMeetingLink(project.value?.meetingUrl) ? project.value.meetingUrl : ''))

watch(
  () => [workspace.status, route.params.projectKey],
  () => {
    if (workspace.status !== 'ready' || route.params.projectKey || !workspace.currentProject) return
    router.replace({ name: 'meetings', params: { projectKey: workspace.currentProject.key }, query: route.query })
  },
  { immediate: true },
)

// ---------- Tabs (?tab=): the meetings, past meetings, the project's Decision Log or its templates ----------
// Offline (Android app) too, from the phone's copy, read-only.
const showsTabs = computed(() => !IS_DEMO)
const TABS = ['past', 'decisions', 'templates']
/** Templates are for whoever schedules meetings (the API checks it too). */
const showsTemplates = computed(() => showsTabs.value && canManage.value)
const tab = computed(() => {
  const asked = route.query.tab
  if (!showsTabs.value || !TABS.includes(asked)) return 'meetings'
  return asked === 'templates' && !showsTemplates.value ? 'meetings' : asked
})
const TAB_TITLES = { meetings: 'Meetings', past: 'Past meetings', decisions: 'Decisions', templates: 'Meeting templates' }
const tabLink = (key) => {
  const query = { ...route.query }
  delete query.meeting
  delete query.minutes
  delete query.decision
  if (TABS.includes(key)) {
    delete query.view
    query.tab = key
  } else {
    delete query.tab
  }
  return { query }
}

watch(
  project,
  (current) => {
    if (current) workspace.selectProject(current.id)
  },
  { immediate: true },
)

watch(
  () => [project.value?.name, tab.value],
  ([name, current]) => {
    if (name) document.title = `${TAB_TITLES[current]} · ${name} · DevFlow`
  },
  { immediate: true },
)

// ---------- Data: the next two weeks, from the start of today ----------
const now = ref(Date.now())
function range() {
  const today = new Date()
  const from = new Date(today.getFullYear(), today.getMonth(), today.getDate())
  return { from, to: new Date(from.getTime() + DAYS_SHOWN * DAY_MS) }
}
const pageData = useMeetingsPageData()
const data = useAsyncData(
  () => project.value?.id,
  (projectId) => pageData.loadUpcoming(projectId, range()),
)
const meetings = computed(() => data.data.value?.meetings ?? [])
// Back online (or offline again): the list and the templates are read again, from the server or the phone.
watch(
  () => auth.isOffline,
  () => {
    data.refresh()
    templatesData.refresh()
  },
)

// ---------- The phone's copy (Android app): when it was kept, or why it couldn't be shown ----------
const syncNote = computed(() =>
  syncNoteOf(data.data.value, 'Offline, read-only. Scheduling and changes need a connection.'),
)
const offlineProblem = computed(() =>
  data.status.value === 'error'
    ? offlineProblemOf(
        data.error.value,
        'This project’s meetings haven’t been saved on this phone yet. Open Meetings once while online, and its upcoming meetings stay available offline.',
      )
    : null,
)

// ---------- Views (?view=): all, mine, or one kind ----------
const showsViews = computed(() => !IS_DEMO)
const view = computed(() => {
  const asked = typeof route.query.view === 'string' ? route.query.view : 'all'
  return showsViews.value && MEETING_VIEWS.some((option) => option.key === asked) ? asked : 'all'
})
const viewLink = (key) => {
  const query = { ...route.query }
  delete query.meeting
  delete query.minutes
  if (key === 'all') delete query.view
  else query.view = key
  return { query }
}
/** The meetings of the view; the one you opened (?meeting=) stays listed whatever the view. */
const shownMeetings = computed(() => {
  const list = filterMeetings(meetings.value, view.value, {
    userId: auth.user?.id ?? null,
    memberIds: project.value?.memberIds ?? [],
  })
  const opened = meetings.value.find((meeting) => meeting.id === requestedId.value)
  return opened && !list.includes(opened) ? [...list, opened] : list
})
const emptyTitle = computed(() => {
  if (view.value === 'mine') return 'None of your meetings in the next two weeks'
  if (view.value !== 'all') return `No ${getMeetingTypeMeta(view.value).plural} in the next two weeks`
  return 'No meetings in the next two weeks'
})
const occurrences = computed(() => flattenOccurrences(shownMeetings.value))
const days = computed(() => groupByDay(occurrences.value))
const isLoading = computed(
  () => isWorkspaceLoading.value || data.status.value === 'idle' || data.status.value === 'loading',
)
const members = computed(() =>
  (project.value?.memberIds ?? []).map((id) => workspace.usersById[id]).filter(Boolean),
)

useLiveEvents((event) => {
  if (event.type === 'resync') {
    data.refreshSoon()
    templatesData.refreshSoon()
  }
  if (event.projectId !== project.value?.id) return
  if (event.type === 'meeting.templates') templatesData.refreshSoon()
  if (event.type === 'meeting.saved') {
    data.refreshSoon()
    if (event.data?.id === highlighted.value?.id) {
      highlighted.value = event.data
      highlightedSaved.value = null
    }
  }
})

// ---------- ?meeting=<id>: highlight it; when it isn't in the next two weeks, show it on its own ----------
const requestedId = computed(() => (typeof route.query.meeting === 'string' ? route.query.meeting : ''))
/**
 * The occurrence of the meeting you opened that shows its details (agenda open, related work): the
 * first that isn't over, else the first.
 */
const openedKey = computed(() => {
  const mine = occurrences.value.filter((item) => item.meeting.id === requestedId.value)
  return (mine.find((item) => !isPast(item)) ?? mine[0])?.key ?? ''
})
/** The opened meeting on its own card, unless it's (now) in the list below. */
const showsHighlighted = computed(
  () => Boolean(highlighted.value) && !occurrences.value.some((item) => item.meeting.id === highlighted.value.id),
)
const highlighted = ref(null)
/** The Android app's copy of the opened meeting: { cachedAt, summaryOnly } (null: the server's answer). */
const highlightedSaved = ref(null)
const highlightedNote = computed(() => {
  const saved = highlightedSaved.value
  if (!saved) return ''
  const when = savedWhen(saved.cachedAt)
  const at = when ? ` Saved on this phone: ${when}.` : ' Saved on this phone.'
  return saved.summaryOnly
    ? `Summary only: this meeting as this project’s meetings list showed it. Its own details weren’t saved on this phone; open it while online to save them.${at}`
    : `Available offline, read-only.${at}`
})
watch(
  () => [requestedId.value, data.status.value],
  async () => {
    highlighted.value = null
    highlightedSaved.value = null
    if (!requestedId.value || data.status.value !== 'success') return
    if (meetings.value.some((meeting) => meeting.id === requestedId.value)) return
    const asked = requestedId.value
    try {
      const loaded = await pageData.loadMeeting(asked, {
        kept: data.data.value?.kept ?? [],
        keptAt: data.data.value?.cachedAt ?? null,
      })
      // Only the answer for the meeting still asked for (the link may have changed meanwhile).
      if (asked === requestedId.value && loaded.meeting.projectId === project.value?.id) {
        highlighted.value = loaded.meeting
        highlightedSaved.value = loaded.fromCache ? { cachedAt: loaded.cachedAt, summaryOnly: loaded.summaryOnly } : null
      }
    } catch {
      highlighted.value = null
      highlightedSaved.value = null
    }
  },
  { immediate: true },
)

function nameOf(userId) {
  return workspace.usersById[userId]?.name ?? 'Someone'
}

function joinUrlOf(meeting) {
  return isSafeMeetingLink(meeting.joinUrl) ? meeting.joinUrl : ''
}

function isPast(occurrence) {
  return new Date(occurrence.endsAt).getTime() <= now.value
}

// ---------- Schedule, edit, cancel ----------
const dialog = reactive({ open: false, meeting: null, startTemplateId: '' })

function openSchedule() {
  if (!canChange.value) return
  dialog.meeting = null
  dialog.startTemplateId = ''
  dialog.open = true
}

function openEdit(meeting) {
  if (!canChange.value) return
  dialog.meeting = meeting
  dialog.startTemplateId = ''
  dialog.open = true
}

// ---------- Meeting templates (whoever schedules meetings; the server's) ----------
const templatesData = useAsyncData(
  () => (showsTemplates.value ? project.value?.id : null),
  (projectId) => pageData.loadTemplates(projectId),
)
const templates = computed(() => {
  const items = templatesData.data.value?.templates?.items
  return Array.isArray(items) ? items : []
})
const templatesNote = computed(() =>
  syncNoteOf(
    templatesData.data.value,
    'Offline, read-only. Scheduling from a template and creating, editing or deleting one need a connection.',
  ),
)
const templatesProblem = computed(() =>
  templatesData.status.value === 'error'
    ? offlineProblemOf(
        templatesData.error.value,
        'This project’s meeting templates haven’t been saved on this phone yet. Open Templates once while online, and they stay available offline.',
      )
    : null,
)
const templatesStatus = computed(() => {
  const status = templatesData.status.value
  if (status === 'error') return 'error'
  return status === 'success' || templatesData.data.value ? 'success' : 'loading'
})
const templateDialog = reactive({ open: false, template: null, initial: null })

function openNewTemplate() {
  if (!canChange.value) return
  Object.assign(templateDialog, { open: true, template: null, initial: null })
}

function openEditTemplate(template) {
  if (!canChange.value) return
  Object.assign(templateDialog, { open: true, template, initial: null })
}

function saveAsTemplate(meeting) {
  if (!canChange.value) return
  Object.assign(templateDialog, { open: true, template: null, initial: templateFromMeeting(meeting) })
}

function scheduleFromTemplate(template) {
  if (!canChange.value) return
  dialog.meeting = null
  dialog.startTemplateId = template.id
  dialog.open = true
}

/** Called by MeetingFormDialog (template mode). Throws on failure so the form can show the error. */
async function saveTemplate(payload) {
  if (templateDialog.template) {
    const saved = await updateMeetingTemplate(templateDialog.template.id, payload, templateDialog.template.version)
    toast.success(`Saved the template “${saved.name}”.`)
  } else {
    const created = await createMeetingTemplate(project.value.id, payload)
    toast.success(`Saved “${created.name}” as a template.`)
  }
  templatesData.refresh()
}

async function removeTemplate(template) {
  if (!canChange.value) return
  const ok = await confirm.ask({
    title: `Delete the template “${template.name}”?`,
    message: 'Meetings scheduled from it stay as they are. This can’t be undone.',
    confirmLabel: 'Delete template',
    cancelLabel: 'Keep it',
    tone: 'danger',
  })
  if (!ok) return
  try {
    await deleteMeetingTemplate(template.id, template.version)
    toast.success(`Deleted the template “${template.name}”.`)
  } catch (err) {
    toast.error(err.message)
  }
  templatesData.refresh()
}

/** Called by MeetingFormDialog. Throws on failure so the form can show the error. */
async function saveMeeting(payload) {
  if (dialog.meeting) {
    const saved = await updateMeeting(dialog.meeting.id, payload, dialog.meeting.version)
    toast.success(`Saved “${saved.title}”.`)
  } else {
    const created = await createMeeting(project.value.id, payload)
    toast.success(`Scheduled “${created.title}”. The people invited were notified.`)
  }
  data.refresh()
}

async function cancel(meeting) {
  if (!canChange.value) return
  const repeats = meeting.repeat !== 'none'
  const ok = await confirm.ask({
    title: `Cancel “${meeting.title}”?`,
    message: repeats
      ? 'Every occurrence of it is cancelled, and everyone invited is told. This can’t be undone.'
      : 'Everyone invited is told. This can’t be undone.',
    confirmLabel: 'Cancel meeting',
    cancelLabel: 'Keep it',
    tone: 'danger',
  })
  if (!ok) return
  try {
    await cancelMeeting(meeting.id, meeting.version)
    toast.success(`Cancelled “${meeting.title}”.`)
    data.refresh()
  } catch (err) {
    toast.error(err.message)
    data.refresh()
  }
}
</script>

<template>
  <div class="meetings-page">
    <div
      v-if="isWorkspaceLoading || (!route.params.projectKey && !hasNoProjects)"
      class="meetings-page__header-skeleton"
      aria-label="Loading meetings"
    >
      <span class="skeleton" style="width: 200px; height: 30px" />
      <span class="skeleton" style="width: 320px; height: 14px" />
    </div>

    <StateMessage
      v-else-if="hasNoProjects"
      icon="folder"
      title="No projects yet"
      description="Meetings belong to a project. Create one to schedule its meetings."
      class="meetings-page__state"
    >
      <RouterLink to="/projects" class="btn btn--secondary btn--sm">Go to Projects</RouterLink>
    </StateMessage>

    <StateMessage
      v-else-if="projectNotFound"
      icon="folder"
      title="Project not found"
      :description="`There's no project with the key “${route.params.projectKey}”.`"
      class="meetings-page__state"
    >
      <RouterLink to="/meetings" class="btn btn--secondary btn--sm">Open Meetings</RouterLink>
    </StateMessage>

    <template v-else-if="project">
      <PageHeader title="Meetings">
        <template #subtitle>
          <span>Calls and scheduled meetings of <strong>{{ project.name }}</strong>, in your time zone.</span>
        </template>
        <template v-if="canChange" #actions>
          <button type="button" class="btn btn--primary" @click="openSchedule">
            <AppIcon name="plus" :size="18" />
            Schedule meeting
          </button>
        </template>
      </PageHeader>

      <section class="call-card" aria-labelledby="call-card-title">
        <div class="call-card__text">
          <h2 id="call-card-title" class="call-card__title">
            <AppIcon name="video" :size="18" />
            Project call
          </h2>
          <p v-if="callLink" class="call-card__meta">
            {{ meetingProvider(callLink) }} ·
            <span class="call-card__link">{{ callLink }}</span>
          </p>
          <p v-else class="call-card__meta">
            {{ project.name }} has no call link yet.
            <RouterLink v-if="canEditSettings" :to="{ name: 'settings', query: { section: 'projects' } }">
              Add one in Settings.
            </RouterLink>
            <template v-else>Its Project Manager, a manager or an admin can add one in Settings.</template>
          </p>
          <p class="call-card__note">
            The call opens in {{ meetingProvider(callLink) || 'its app' }}. DevFlow tells the team who started a call
            and when, but can’t see who is in it.
          </p>
        </div>
        <CallActions :project="project" />
      </section>

      <nav v-if="showsTabs" class="meetings-tabs" aria-label="Meetings page">
        <RouterLink
          :to="tabLink('meetings')"
          class="meetings-tabs__link"
          :class="{ 'is-active': tab === 'meetings' }"
          :aria-current="tab === 'meetings' ? 'page' : undefined"
        >
          <AppIcon name="calendar" :size="16" />
          Meetings
        </RouterLink>
        <RouterLink
          :to="tabLink('past')"
          class="meetings-tabs__link"
          :class="{ 'is-active': tab === 'past' }"
          :aria-current="tab === 'past' ? 'page' : undefined"
        >
          <AppIcon name="clock" :size="16" />
          Past meetings
        </RouterLink>
        <RouterLink
          :to="tabLink('decisions')"
          class="meetings-tabs__link"
          :class="{ 'is-active': tab === 'decisions' }"
          :aria-current="tab === 'decisions' ? 'page' : undefined"
        >
          <AppIcon name="flag" :size="16" />
          Decisions
        </RouterLink>
        <RouterLink
          v-if="showsTemplates"
          :to="tabLink('templates')"
          class="meetings-tabs__link"
          :class="{ 'is-active': tab === 'templates' }"
          :aria-current="tab === 'templates' ? 'page' : undefined"
        >
          <AppIcon name="copy" :size="16" />
          Templates
        </RouterLink>
      </nav>

      <DecisionLog
        v-if="tab === 'decisions'"
        :key="`decisions-${project.id}`"
        :project="project"
        :members="members"
        :users-by-id="workspace.usersById"
        :current-user-id="auth.user?.id ?? null"
      />

      <PastMeetings v-else-if="tab === 'past'" :key="`past-${project.id}`" :project="project" />

      <template v-else-if="tab === 'templates'">
        <OfflineNote v-if="templatesNote && templatesStatus === 'success'" :text="templatesNote" />
        <StateMessage
          v-if="templatesProblem"
          :icon="templatesProblem.icon"
          :title="templatesProblem.title"
          :description="templatesProblem.description"
          class="meetings-page__state"
        />
        <MeetingTemplates
          v-else
          :templates="templates"
          :status="templatesStatus"
          :error="templatesData.error.value"
          :can-manage="canChange"
          @create="openNewTemplate"
          @schedule="scheduleFromTemplate"
          @edit="openEditTemplate"
          @delete="removeTemplate"
          @retry="templatesData.reload()"
        />
      </template>

      <template v-else>
        <nav v-if="showsViews" class="meeting-views" aria-label="Meeting views">
          <RouterLink
            v-for="option in MEETING_VIEWS"
            :key="option.key"
            :to="viewLink(option.key)"
            class="meeting-views__link"
            :class="{ 'is-active': view === option.key }"
            :aria-current="view === option.key ? 'page' : undefined"
          >
            {{ option.label }}
          </RouterLink>
        </nav>

        <section
          v-if="showsHighlighted"
          class="meeting-card meeting-card--single"
          :class="{ 'is-cancelled': highlighted.cancelledAt }"
          aria-label="The meeting you opened"
        >
          <div class="meeting-card__body">
            <OfflineNote v-if="highlightedNote" class="meeting-card__offline" :text="highlightedNote" />
            <p class="meeting-card__title">
              {{ highlighted.title }}
              <BaseBadge v-if="meetingTypeOf(highlighted) !== 'general'" :tone="getMeetingTypeMeta(meetingTypeOf(highlighted)).tone">
                {{ getMeetingTypeMeta(meetingTypeOf(highlighted)).label }}
              </BaseBadge>
              <BaseBadge v-if="highlighted.cancelledAt" tone="red">Cancelled</BaseBadge>
            </p>
            <p class="meeting-card__meta">
              {{ repeatLabel(highlighted) }} · {{ formatMeetingDay(highlighted.occurrences[0] ?? highlighted.startsAt) }},
              {{ formatMeetingTime(highlighted.occurrences[0] ?? highlighted.startsAt) }} ·
              {{ formatDuration(highlighted.durationMinutes) }} · {{ invitedLabel(highlighted) }}
            </p>
            <p v-if="highlighted.agenda" class="meeting-card__agenda">{{ highlighted.agenda }}</p>
            <MeetingAgenda :meeting="highlighted" open show-empty />
          </div>
          <MeetingWorkflow
            v-if="showsWorkItems"
            :key="highlighted.id"
            class="meeting-card__work"
            :meeting="highlighted"
            :project="project"
          />
          <MeetingWorkItems
            v-if="showsWorkItems"
            class="meeting-card__work"
            :meeting="highlighted"
            :project="project"
            :can-manage="canChange"
            :can-see-bugs="canSeeBugs"
            :can-create-tasks="canCreateTasks"
          />
          <MeetingAttachments
            v-if="showsWorkItems"
            :key="`files-${highlighted.id}`"
            class="meeting-card__work"
            :meeting="highlighted"
            :project="project"
          />
          <MeetingMinutes
            v-if="showsWorkItems"
            :key="`minutes-${highlighted.id}`"
            class="meeting-card__work"
            :meeting="highlighted"
            :project="project"
            :can-create-tasks="canCreateTasks"
          />
          <MeetingHistory
            v-if="showsWorkItems"
            :key="`history-${highlighted.id}`"
            class="meeting-card__work"
            :meeting="highlighted"
            :project="project"
          />
        </section>

        <OfflineNote v-if="syncNote && data.status.value === 'success'" :text="syncNote" />

        <StateMessage
          v-if="offlineProblem"
          :icon="offlineProblem.icon"
          :title="offlineProblem.title"
          :description="offlineProblem.description"
          class="meetings-page__state"
        />

        <StateMessage
          v-else-if="data.status.value === 'error'"
          variant="error"
          title="Couldn't load meetings"
          :description="data.error.value?.message"
          retryable
          @retry="data.reload()"
        />

        <div v-else-if="isLoading" class="meetings-list" aria-busy="true" aria-label="Loading meetings">
          <span v-for="n in 3" :key="n" class="skeleton" style="height: 76px; border-radius: 8px" />
        </div>

        <StateMessage
          v-else-if="days.length === 0"
          icon="calendar"
          :title="emptyTitle"
          :description="
            canChange
              ? 'Schedule a standup, a planning session or a review. Everyone invited gets a reminder 10 minutes before.'
              : 'Meetings scheduled for this project will be listed here.'
          "
          class="meetings-page__state"
        >
          <button v-if="canChange" type="button" class="btn btn--primary btn--sm" @click="openSchedule">
            Schedule meeting
          </button>
        </StateMessage>

        <div v-else class="meetings-list">
          <section v-for="day in days" :key="day.day" class="meetings-day" :aria-label="day.day">
            <h2 class="meetings-day__title">{{ day.day }}</h2>
            <ul role="list" class="meetings-day__items">
              <li
                v-for="item in day.items"
                :key="item.key"
                class="meeting-card"
                :class="{
                  'is-live': isLive(item, now),
                  'is-past': isPast(item),
                  'is-highlighted': item.meeting.id === requestedId,
                }"
              >
                <div class="meeting-card__time">
                  <strong>{{ formatMeetingTime(item.startsAt) }}</strong>
                  <span>{{ formatMeetingTime(item.endsAt) }}</span>
                </div>
                <div class="meeting-card__body">
                  <p class="meeting-card__title">
                    <RouterLink :to="{ query: { ...route.query, meeting: item.meeting.id, minutes: undefined } }" class="meeting-card__link">
                      {{ item.meeting.title }}
                    </RouterLink>
                    <BaseBadge
                      v-if="meetingTypeOf(item.meeting) !== 'general'"
                      :tone="getMeetingTypeMeta(meetingTypeOf(item.meeting)).tone"
                    >
                      {{ getMeetingTypeMeta(meetingTypeOf(item.meeting)).label }}
                    </BaseBadge>
                    <BaseBadge v-if="isLive(item, now)" tone="teal" dot>Now</BaseBadge>
                  </p>
                  <p class="meeting-card__meta">
                    {{ repeatLabel(item.meeting) }} · {{ formatDuration(item.meeting.durationMinutes) }} ·
                    {{ invitedLabel(item.meeting) }}
                    <template v-if="zoneNote(item.meeting, item.startsAt, viewerZone)">
                      · {{ zoneNote(item.meeting, item.startsAt, viewerZone) }}
                    </template>
                  </p>
                  <p v-if="item.meeting.agenda" class="meeting-card__agenda">{{ item.meeting.agenda }}</p>
                  <MeetingAgenda
                    :meeting="item.meeting"
                    :open="item.key === openedKey"
                    :show-empty="item.key === openedKey"
                  />
                  <p class="meeting-card__by">Scheduled by {{ nameOf(item.meeting.createdBy) }}</p>
                </div>
                <div class="meeting-card__actions">
                  <a
                    v-if="joinUrlOf(item.meeting) && !isPast(item) && !auth.isOffline"
                    :href="joinUrlOf(item.meeting)"
                    target="_blank"
                    rel="noopener noreferrer"
                    class="btn btn--sm"
                    :class="isLive(item, now) ? 'btn--primary' : 'btn--secondary'"
                  >
                    <AppIcon name="video" :size="16" />
                    Join
                  </a>
                  <template v-if="canChange">
                    <button
                      type="button"
                      class="btn btn--ghost btn--sm"
                      :aria-label="`Edit ${item.meeting.title}`"
                      @click="openEdit(item.meeting)"
                    >
                      <AppIcon name="pencil" :size="16" />
                      Edit
                    </button>
                    <button
                      type="button"
                      class="btn btn--ghost btn--sm"
                      :aria-label="`Cancel ${item.meeting.title}`"
                      @click="cancel(item.meeting)"
                    >
                      <AppIcon name="ban" :size="16" />
                      Cancel
                    </button>
                    <button
                      v-if="showsTemplates"
                      type="button"
                      class="btn btn--ghost btn--sm"
                      :aria-label="`Save ${item.meeting.title} as a template`"
                      @click="saveAsTemplate(item.meeting)"
                    >
                      <AppIcon name="copy" :size="16" />
                      Save as template
                    </button>
                  </template>
                </div>
                <MeetingWorkflow
                  v-if="showsWorkItems && item.key === openedKey"
                  :key="item.meeting.id"
                  class="meeting-card__work"
                  :meeting="item.meeting"
                  :project="project"
                />
                <MeetingWorkItems
                  v-if="showsWorkItems && item.key === openedKey"
                  class="meeting-card__work"
                  :meeting="item.meeting"
                  :project="project"
                  :can-manage="canChange"
                  :can-see-bugs="canSeeBugs"
                  :can-create-tasks="canCreateTasks"
                />
                <MeetingAttachments
                  v-if="showsWorkItems && item.key === openedKey"
                  :key="`files-${item.meeting.id}`"
                  class="meeting-card__work"
                  :meeting="item.meeting"
                  :project="project"
                />
                <MeetingMinutes
                  v-if="showsWorkItems && item.key === openedKey"
                  :key="`minutes-${item.meeting.id}`"
                  class="meeting-card__work"
                  :meeting="item.meeting"
                  :project="project"
                  :can-create-tasks="canCreateTasks"
                />
                <MeetingHistory
                  v-if="showsWorkItems && item.key === openedKey"
                  :key="`history-${item.meeting.id}`"
                  class="meeting-card__work"
                  :meeting="item.meeting"
                  :project="project"
                />
              </li>
            </ul>
          </section>
        </div>
      </template>

      <!-- Mounted only while open: the schedule and template forms use the same field ids. -->
      <MeetingFormDialog
        v-if="dialog.open"
        :open="dialog.open"
        :meeting="dialog.meeting"
        :project="project"
        :members="members"
        :current-user-id="auth.user?.id ?? null"
        :submit="saveMeeting"
        :templates="showsTemplates ? templates : []"
        :start-template-id="dialog.startTemplateId"
        @close="dialog.open = false"
      />

      <MeetingFormDialog
        v-if="showsTemplates && templateDialog.open"
        mode="template"
        :open="templateDialog.open"
        :template="templateDialog.template"
        :initial-template="templateDialog.initial"
        :project="project"
        :members="members"
        :current-user-id="auth.user?.id ?? null"
        :submit="saveTemplate"
        @close="templateDialog.open = false"
      />
    </template>
  </div>
</template>

<style scoped>
.meetings-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  max-width: 960px;
}

.meetings-page__header-skeleton {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.call-card {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-4) var(--space-5);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

.call-card__text {
  display: flex;
  flex: 1 1 280px; /* on phones the text takes the row and the buttons wrap below it */
  flex-direction: column;
  gap: var(--space-1);
  min-width: 0;
}

.call-card__title {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
}

.call-card__meta {
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.call-card__link {
  color: var(--color-text-muted);
}

.call-card__note {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.meetings-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
}

.meetings-day__title {
  margin-bottom: var(--space-2);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
  text-transform: uppercase;
  letter-spacing: 0.04em;
}

.meetings-day__items {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.meeting-card {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: var(--space-3) var(--space-4);
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
}

.meeting-card.is-live {
  border-color: var(--tone-teal-fg);
}

.meeting-card.is-past {
  opacity: 0.65;
}

.meeting-card.is-highlighted {
  box-shadow: 0 0 0 2px var(--tone-blue-fg);
}

.meeting-card.is-cancelled .meeting-card__title {
  text-decoration: line-through;
}

.meeting-card__time {
  display: flex;
  flex-direction: column;
  min-width: 72px;
  font-size: var(--text-sm);
  color: var(--color-text-muted);
}

.meeting-card__time strong {
  color: var(--color-text);
}

.meeting-card__body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 2px;
  min-width: 200px;
}

.meeting-card__title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  font-weight: var(--weight-semibold);
}

.meeting-card__meta,
.meeting-card__by {
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.meeting-card__by {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.meeting-card__agenda {
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.meeting-card__link {
  color: inherit;
  text-decoration: none;
}

.meeting-card__link:hover {
  text-decoration: underline;
}

.meeting-card__work {
  flex-basis: 100%;
}

.meeting-card__offline {
  margin-bottom: var(--space-2);
}

.meetings-tabs {
  display: flex;
  gap: var(--space-1);
  overflow-x: auto;
  border-bottom: 1px solid var(--color-border);
  scrollbar-width: none;
}

/*
 * When the room runs out (a phone, or a narrow browser window whose scrollbar takes part of the width),
 * a tab shrinks and a long label ("Past meetings") wraps onto two lines instead of pushing Templates out
 * of sight. With room to spare, nothing shrinks or wraps.
 */
.meetings-tabs__link {
  display: inline-flex;
  flex: 0 1 auto;
  align-items: center;
  gap: var(--space-2);
  min-height: 44px;
  padding: 0 var(--space-3);
  margin-bottom: -1px;
  border-bottom: 2px solid transparent;
  color: var(--color-text-secondary);
  font-weight: var(--weight-medium);
  line-height: 1.2;
  text-align: center;
  text-decoration: none;
}

/* Four tabs fit a phone without their icons (up to 519 px: with them, a 480 px browser window was too narrow). */
@media (max-width: 519px) {
  .meetings-tabs__link {
    gap: var(--space-1);
    padding: 0 var(--space-2);
  }

  .meetings-tabs__link :deep(svg) {
    display: none;
  }
}

/* The narrowest phones (320 px): all four tabs fit, so Templates isn't cut off out of sight (Step 9 review). */
@media (max-width: 379px) {
  .meetings-tabs {
    gap: 0;
  }

  .meetings-tabs__link {
    padding: 0 var(--space-1);
    font-size: var(--text-sm);
  }
}

.meetings-tabs__link:hover {
  color: var(--color-text);
}

.meetings-tabs__link.is-active {
  border-bottom-color: var(--tone-blue-fg);
  color: var(--color-text);
}

.meeting-views {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
  padding: var(--space-1);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
}

.meeting-views__link {
  display: inline-flex;
  align-items: center;
  min-height: 36px;
  padding: 0 var(--space-3);
  border-radius: var(--radius-sm);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  text-decoration: none;
}

.meeting-views__link:hover {
  background: var(--color-bg-hover);
}

.meeting-views__link.is-active {
  background: var(--color-bg-subtle);
  color: var(--color-text);
  box-shadow: inset 0 -2px 0 var(--tone-blue-fg);
}

.meeting-card__actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.meeting-card__actions .btn {
  text-decoration: none;
}

@media (max-width: 559px) {
  .call-card {
    padding: var(--space-4);
  }

  .meeting-card__actions {
    width: 100%;
  }
}
</style>
