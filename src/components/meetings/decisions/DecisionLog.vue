<script setup>
/*
 * The project's Decision Log (the Meetings page's Decisions tab): every decision of the project, newest
 * first, recorded here or taken from published Minutes of Meeting. Search and filters run on the server.
 * Whoever may schedule meetings (meetings.manage) records decisions, edits them and changes their status;
 * nothing is ever deleted (superseded, reversed; withdrawn when a minutes revision removes one).
 * ?decision=<number> highlights one (the minutes link to their decisions). Updates live
 * ("meeting.decisions"). Plain text only (never HTML). Not shown in demo mode (the parent decides).
 *
 * Android app (Step 1A): the whole log is kept on the phone; offline (or with the server out of reach)
 * it's searched and filtered on the phone with the server's rules (filterDecisions), read-only: nothing
 * can be recorded, edited or have its status changed. That copy is only the latest server response kept
 * (at most the newest 500 decisions, as of the last sync).
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import OfflineNote from '../OfflineNote.vue'
import DecisionFormDialog from './DecisionFormDialog.vue'
import DecisionStatusDialog from './DecisionStatusDialog.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { offlineProblemOf, syncNoteOf, useMeetingsPageData } from '@/composables/useMeetingsPageData.js'
import { useAuthStore } from '@/stores/authStore.js'
import { changeDecisionStatus, createDecision, fetchDecisions, updateDecision } from '@/services/decisionService.js'
import { useToastStore } from '@/stores/toastStore.js'
import { formatDateTime } from '@/utils/dates.js'
import { minutesDateLabel } from '@/utils/meetingMinutes.js'
import {
  DECISION_LIMITS,
  DECISION_SOURCES,
  DECISION_STATUSES,
  hasFilters,
  meetingOptions,
  sourceLabel,
  statusMeta,
} from '@/utils/decisions.js'

const SEARCH_DELAY_MS = 300

const props = defineProps({
  project: { type: Object, required: true },
  members: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  currentUserId: { type: String, default: null },
})

const route = useRoute()
const router = useRouter()
const toast = useToastStore()
const auth = useAuthStore()
const pageData = useMeetingsPageData()

// ---------- Filters (sent to the server) ----------
const filters = reactive({ q: '', status: '', source: '', meetingId: '', from: '', to: '' })
const search = ref('')
let searchTimer = null
watch(search, (value) => {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    filters.q = value.slice(0, DECISION_LIMITS.query)
  }, SEARCH_DELAY_MS)
})
const filtered = computed(() => hasFilters(filters))

function clearFilters() {
  clearTimeout(searchTimer)
  search.value = ''
  Object.assign(filters, { q: '', status: '', source: '', meetingId: '', from: '', to: '' })
}

const data = useAsyncData(
  () => (props.project?.id ? JSON.stringify({ projectId: props.project.id, ...filters }) : null),
  () => pageData.loadDecisions(props.project.id, { ...filters }),
)
const list = computed(() => data.data.value?.list ?? null)
const decisions = computed(() => (Array.isArray(list.value?.items) ? list.value.items : []))
/** Recording and changing decisions need the server: never offline (the phone's copy says false too). */
const canManage = computed(() => Boolean(list.value?.canManage) && !auth.isOffline)
const canEditDecision = (decision) => Boolean(decision?.canEdit) && !auth.isOffline

// ---------- The phone's copy (Android app) ----------
const syncNote = computed(() =>
  syncNoteOf(
    data.data.value,
    'Offline: the Decision Log saved on this phone, searched and filtered here. Recording and changing decisions need a connection.',
  ),
)
const offlineProblem = computed(() =>
  data.status.value === 'error' && !list.value
    ? offlineProblemOf(
        data.error.value,
        'This project’s Decision Log hasn’t been saved on this phone yet. Open Decisions once while online, and it stays available offline.',
      )
    : null,
)
// Back online (or offline again): read again, from the server or the phone.
watch(
  () => auth.isOffline,
  () => data.refresh(),
)
const isFirstLoad = computed(() => !list.value && (data.status.value === 'loading' || data.status.value === 'idle'))

/** The meetings seen in any list so far: filtering by one keeps the others in the menu. */
const knownMeetings = ref([])
watch(decisions, (items) => {
  const merged = new Map(knownMeetings.value.map((meeting) => [meeting.id, meeting]))
  meetingOptions(items).forEach((meeting) => merged.set(meeting.id, meeting))
  knownMeetings.value = [...merged.values()].sort((a, b) => a.title.localeCompare(b.title))
})

useLiveEvents((event) => {
  if (event.type === 'resync') data.refreshSoon()
  if (event.type === 'meeting.decisions' && event.projectId === props.project?.id) data.refreshSoon()
})

// ---------- ?decision=<number>: highlight it ----------
const highlighted = computed(() => Number(route.query.decision) || null)
watch(
  () => [highlighted.value, decisions.value],
  async ([number]) => {
    if (!number || !decisions.value.some((decision) => decision.number === number)) return
    await nextTick()
    document.getElementById(`decision-${number}`)?.scrollIntoView({ block: 'center', behavior: 'smooth' })
  },
  { immediate: true },
)

/** Shows another decision of the log (filters cleared, so it's listed). */
function showDecision(number) {
  clearFilters()
  router.replace({ query: { ...route.query, decision: String(number) } })
}

// ---------- People and links ----------
const person = (id) => props.usersById[id] ?? null
const nameOf = (id) => person(id)?.name ?? 'A former member'
function minutesLink(decision) {
  return {
    name: 'meetings',
    params: { projectKey: props.project.key },
    query: { meeting: decision.meetingId, minutes: decision.occurrenceDate },
  }
}

// ---------- Record, edit, change status ----------
/** Every decision of the project (unfiltered), for "Replaces" and "Replaced by". */
const allDecisions = ref([])
async function loadAll() {
  try {
    allDecisions.value = (await fetchDecisions(props.project.id)).items
  } catch {
    allDecisions.value = decisions.value
  }
}

const form = reactive({ open: false, decision: null })
const status = reactive({ open: false, decision: null })

function openRecord() {
  if (!canManage.value) return
  form.decision = null
  form.open = true
  loadAll()
}

function openEdit(decision) {
  if (!canEditDecision(decision)) return
  form.decision = decision
  form.open = true
}

function openStatus(decision) {
  if (!canEditDecision(decision)) return
  status.decision = decision
  status.open = true
  loadAll()
}

/** A version conflict: the list reloads, so the next try starts from what's saved now. */
function afterFailure(err) {
  if (err?.code === 'version_conflict') data.refresh()
  throw err
}

async function saveDecision(payload) {
  try {
    if (form.decision) {
      const saved = await updateDecision(form.decision.id, payload, form.decision.version)
      toast.success(`Saved decision #${saved.number}.`)
    } else {
      const created = await createDecision(props.project.id, payload)
      toast.success(`Recorded decision #${created.number}.`)
    }
    data.refresh()
  } catch (err) {
    afterFailure(err)
  }
}

async function saveStatus(payload) {
  try {
    const saved = await changeDecisionStatus(status.decision.id, payload, status.decision.version)
    toast.success(`Decision #${saved.number} is ${statusMeta(saved.status).label.toLowerCase()}.`)
    data.refresh()
  } catch (err) {
    afterFailure(err)
  }
}

const countLabel = computed(() => {
  const total = list.value?.total ?? 0
  const noun = total === 1 ? 'decision' : 'decisions'
  // The phone's copy of a log the server cut: only its newest decisions are there to count.
  if (data.data.value?.fromCache && list.value?.truncated) {
    return `${total} ${noun}${filtered.value ? ' match' : ''} (only the newest decisions are saved on this phone)`
  }
  if (list.value?.truncated) return `Showing the newest ${decisions.value.length} of ${total} ${noun}`
  return `${total} ${noun}${filtered.value ? ' match' : ''}`
})
</script>

<template>
  <section class="decision-log" aria-labelledby="decision-log-title">
    <div class="decision-log__header">
      <div>
        <h2 id="decision-log-title" class="decision-log__title">
          <AppIcon name="flag" :size="18" />
          Decision Log
        </h2>
        <p class="decision-log__intro">
          What {{ project.name }} decided, why, and what replaced it. Decisions in published minutes are added here
          automatically.
        </p>
      </div>
      <button v-if="canManage" type="button" class="btn btn--primary" @click="openRecord">
        <AppIcon name="plus" :size="18" />
        Record decision
      </button>
    </div>

    <OfflineNote v-if="syncNote" :text="syncNote" />

    <div class="decision-filters" role="search" aria-label="Filter decisions">
      <div class="decision-filters__search">
        <label class="visually-hidden" for="decision-search">Search decisions</label>
        <input
          id="decision-search"
          v-model="search"
          class="form-control"
          type="search"
          placeholder="Search what was decided and why"
          autocomplete="off"
          :maxlength="DECISION_LIMITS.query"
        />
      </div>
      <div class="decision-filters__field">
        <label class="decision-filters__label" for="decision-filter-status">Status</label>
        <select id="decision-filter-status" v-model="filters.status" class="form-control">
          <option value="">Any status</option>
          <option v-for="option in DECISION_STATUSES" :key="option.value" :value="option.value">{{ option.label }}</option>
        </select>
      </div>
      <div class="decision-filters__field">
        <label class="decision-filters__label" for="decision-filter-source">Source</label>
        <select id="decision-filter-source" v-model="filters.source" class="form-control">
          <option value="">Any source</option>
          <option v-for="option in DECISION_SOURCES" :key="option.value" :value="option.value">{{ option.label }}</option>
        </select>
      </div>
      <div class="decision-filters__field">
        <label class="decision-filters__label" for="decision-filter-meeting">Meeting</label>
        <select id="decision-filter-meeting" v-model="filters.meetingId" class="form-control">
          <option value="">Any meeting</option>
          <option v-for="meeting in knownMeetings" :key="meeting.id" :value="meeting.id">{{ meeting.title }}</option>
        </select>
      </div>
      <div class="decision-filters__field">
        <label class="decision-filters__label" for="decision-filter-from">Decided from</label>
        <input id="decision-filter-from" v-model="filters.from" class="form-control" type="date" :max="filters.to || undefined" />
      </div>
      <div class="decision-filters__field">
        <label class="decision-filters__label" for="decision-filter-to">to</label>
        <input id="decision-filter-to" v-model="filters.to" class="form-control" type="date" :min="filters.from || undefined" />
      </div>
    </div>

    <div v-if="list" class="decision-log__summary">
      <span aria-live="polite">{{ countLabel }}</span>
      <button v-if="filtered || search" type="button" class="btn btn--ghost btn--sm" @click="clearFilters">
        Clear filters
      </button>
    </div>

    <div v-if="data.status.value === 'error' && list" class="form-alert" role="alert">
      <AppIcon name="alert" :size="16" />
      <span>Couldn’t update the list: {{ data.error.value?.message }} The decisions below may be out of date.</span>
      <button type="button" class="btn btn--ghost btn--sm" @click="data.reload()">Try again</button>
    </div>

    <StateMessage
      v-if="offlineProblem"
      :icon="offlineProblem.icon"
      :title="offlineProblem.title"
      :description="offlineProblem.description"
    />

    <StateMessage
      v-else-if="data.status.value === 'error' && !list"
      variant="error"
      title="Couldn’t load the decisions"
      :description="data.error.value?.message"
      retryable
      @retry="data.reload()"
    />

    <div v-else-if="isFirstLoad" class="decision-log__list" aria-busy="true" aria-label="Loading decisions">
      <span v-for="n in 3" :key="n" class="skeleton" style="height: 96px; border-radius: 8px" />
    </div>

    <StateMessage
      v-else-if="!decisions.length && filtered"
      icon="search"
      title="No decisions match"
      description="Try other words, or clear the filters."
      compact
    >
      <button type="button" class="btn btn--secondary btn--sm" @click="clearFilters">Clear filters</button>
    </StateMessage>

    <StateMessage
      v-else-if="!decisions.length"
      icon="flag"
      title="No decisions yet"
      :description="
        canManage
          ? 'Record a decision here, or publish minutes with decisions: they’re added automatically.'
          : 'Decisions recorded here or in published minutes will be listed here.'
      "
    >
      <button v-if="canManage" type="button" class="btn btn--primary btn--sm" @click="openRecord">Record decision</button>
    </StateMessage>

    <ol v-else class="decision-log__list" :aria-busy="data.status.value === 'loading'">
      <li
        v-for="decision in decisions"
        :id="`decision-${decision.number}`"
        :key="decision.id"
        class="decision-card"
        :class="{ 'is-highlighted': decision.number === highlighted, [`is-${decision.status}`]: true }"
      >
        <div class="decision-card__head">
          <span class="decision-card__number">#{{ decision.number }}</span>
          <p class="decision-card__title">{{ decision.title }}</p>
          <BaseBadge :tone="statusMeta(decision.status).tone">{{ statusMeta(decision.status).label }}</BaseBadge>
        </div>

        <p class="decision-card__meta">
          <span>Decided {{ minutesDateLabel(decision.decidedOn) }}</span>
          <span v-if="decision.deciderIds.length" class="decision-card__people">
            by
            <span v-for="id in decision.deciderIds" :key="id" class="decision-card__person">
              <BaseAvatar :user="person(id)" :size="18" decorative />
              {{ nameOf(id) }}
            </span>
          </span>
        </p>
        <p class="decision-card__source">
          <RouterLink v-if="decision.source === 'minutes' && decision.meetingId && decision.occurrenceDate" :to="minutesLink(decision)">
            {{ sourceLabel(decision) }}
          </RouterLink>
          <template v-else>{{ sourceLabel(decision) }}</template>
        </p>

        <p v-if="decision.rationale" class="decision-card__rationale">{{ decision.rationale }}</p>

        <p v-if="decision.status === 'superseded' && decision.supersededBy" class="decision-card__status-note">
          Superseded by
          <button type="button" class="decision-card__ref" @click="showDecision(decision.supersededBy.number)">
            #{{ decision.supersededBy.number }} {{ decision.supersededBy.title }}
          </button>
          <template v-if="decision.statusReason"> — {{ decision.statusReason }}</template>
        </p>
        <p v-else-if="decision.status !== 'active' && decision.statusReason" class="decision-card__status-note">
          {{ statusMeta(decision.status).label }}: {{ decision.statusReason }}
        </p>
        <p v-if="decision.supersedes.length" class="decision-card__status-note">
          Replaces
          <template v-for="(older, index) in decision.supersedes" :key="older.id">
            <template v-if="index">, </template>
            <button type="button" class="decision-card__ref" @click="showDecision(older.number)">#{{ older.number }}</button>
          </template>
        </p>

        <div v-if="decision.tasks.length || decision.hiddenTaskCount" class="decision-card__tasks">
          <TaskKeyLink
            v-for="task in decision.tasks"
            :key="task.id"
            :task="{ key: task.key, type: task.type }"
            :project-key="project.key"
          />
          <span v-if="decision.hiddenTaskCount" class="decision-card__muted">
            + {{ decision.hiddenTaskCount }} {{ decision.hiddenTaskCount === 1 ? 'bug' : 'bugs' }} you can’t see
          </span>
        </div>

        <div class="decision-card__foot">
          <span class="decision-card__muted">
            Recorded by {{ nameOf(decision.recordedBy) }} · {{ formatDateTime(decision.recordedAt) }}
            <template v-if="decision.statusChangedBy">
              · {{ statusMeta(decision.status).label }} by {{ nameOf(decision.statusChangedBy) }}
            </template>
          </span>
          <span v-if="canEditDecision(decision)" class="decision-card__actions">
            <button type="button" class="btn btn--ghost btn--sm" :aria-label="`Edit decision #${decision.number}`" @click="openEdit(decision)">
              <AppIcon name="pencil" :size="16" />
              Edit
            </button>
            <button
              type="button"
              class="btn btn--ghost btn--sm"
              :aria-label="`Change the status of decision #${decision.number}`"
              @click="openStatus(decision)"
            >
              <AppIcon name="flag" :size="16" />
              Status
            </button>
          </span>
        </div>
      </li>
    </ol>

    <DecisionFormDialog
      :open="form.open"
      :project="project"
      :decision="form.decision"
      :decisions="allDecisions"
      :members="members"
      :current-user-id="currentUserId"
      :submit="saveDecision"
      @close="form.open = false"
    />
    <DecisionStatusDialog
      :open="status.open"
      :decision="status.decision"
      :decisions="allDecisions"
      :submit="saveStatus"
      @close="status.open = false"
    />
  </section>
</template>

<style scoped>
.decision-log {
  display: grid;
  gap: var(--space-4);
  container-type: inline-size;
}

.decision-log__header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
}

.decision-log__title {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
}

.decision-log__intro {
  max-width: 60ch;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.decision-filters {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 150px), 1fr));
  gap: var(--space-2) var(--space-3);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
}

.decision-filters__search {
  grid-column: 1 / -1;
}

.decision-filters__field {
  display: grid;
  gap: 4px;
  min-width: 0;
}

.decision-filters__label {
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
}

.decision-log__summary {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.decision-log__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.decision-card {
  display: grid;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--color-border);
  border-left: 3px solid var(--tone-teal-fg);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  scroll-margin-top: var(--space-6, 24px);
}

.decision-card.is-superseded {
  border-left-color: var(--tone-amber-fg);
}

.decision-card.is-reversed {
  border-left-color: var(--tone-red-fg);
}

.decision-card.is-withdrawn {
  border-left-color: var(--color-border);
}

.decision-card.is-superseded .decision-card__title,
.decision-card.is-reversed .decision-card__title,
.decision-card.is-withdrawn .decision-card__title {
  color: var(--color-text-secondary);
}

.decision-card.is-highlighted {
  box-shadow: 0 0 0 2px var(--tone-blue-fg);
}

.decision-card__head {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
}

.decision-card__number {
  flex-shrink: 0;
  color: var(--color-text-muted);
  font-weight: var(--weight-semibold);
  font-variant-numeric: tabular-nums;
}

.decision-card__title {
  flex: 1;
  min-width: 0;
  font-weight: var(--weight-semibold);
  overflow-wrap: anywhere;
  white-space: pre-line;
}

.decision-card__meta,
.decision-card__source,
.decision-card__status-note {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px var(--space-2);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.decision-card__people {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px var(--space-2);
}

.decision-card__person {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.decision-card__rationale {
  overflow-wrap: anywhere;
  white-space: pre-line;
}

.decision-card__ref {
  padding: 0;
  border: 0;
  background: none;
  color: var(--color-primary-600, var(--tone-blue-fg));
  font: inherit;
  text-align: left;
  text-decoration: underline;
  cursor: pointer;
  overflow-wrap: anywhere;
}

.decision-card__tasks {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-2);
}

.decision-card__foot {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  margin-top: var(--space-1);
}

.decision-card__muted {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.decision-card__actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

@container (max-width: 420px) {
  .decision-card {
    padding: var(--space-3);
  }
}
</style>
