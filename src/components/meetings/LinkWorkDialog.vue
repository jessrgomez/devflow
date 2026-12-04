<script setup>
/*
 * Link existing work to a meeting: "Link Task" (the project's tasks and stories) or "Link Issue / Bug"
 * (its bugs). Search, filter by status and assignee, pick several, then link them in one request.
 * Items already linked are shown as linked and can't be picked again. Cancel changes nothing.
 * Nothing is created: only links (POST /api/meetings/{id}/work-items).
 */
import { computed, nextTick, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import TaskStatusBadge from '@/components/tasks/TaskStatusBadge.vue'
import TaskTypeIcon from '@/components/tasks/TaskTypeIcon.vue'
import { BUG_STATUSES, getBugStatusMeta, getSeverityMeta } from '@/constants/bugMeta.js'
import { TASK_STATUSES } from '@/constants/taskMeta.js'
import { fetchBugs } from '@/services/bugService.js'
import { linkMeetingWorkItems } from '@/services/meetingService.js'
import { fetchProjectTasks } from '@/services/taskService.js'
import { LINK_BATCH_MAX, countLabel, filterCandidates, taskCandidates, toggleSelected } from '@/utils/meetingWorkItems.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  /** 'tasks' (tasks and stories) or 'bugs' (issues and bugs). */
  mode: { type: String, default: 'tasks' },
  meetingId: { type: String, required: true },
  project: { type: Object, required: true },
  /** Task ids already linked to the meeting. */
  linkedIds: { type: Array, default: () => [] },
  /** The project's members, for the assignee filter. */
  members: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
})

const emit = defineEmits(['close', 'linked'])

const isBugs = computed(() => props.mode === 'bugs')
const title = computed(() => (isBugs.value ? 'Link issues and bugs' : 'Link tasks'))
const statuses = computed(() => (isBugs.value ? BUG_STATUSES : TASK_STATUSES))

const candidates = ref([])
const loadState = ref('idle') // idle | loading | success | error
const loadError = ref('')
const query = ref('')
const status = ref('')
const assigneeId = ref('')
const selected = ref([])
/** The picked items themselves, so picks stay listed when a new bug search no longer finds them. */
const chosen = ref({})
/** Bugs: how many match on the server (the list shows the first page). */
const totalItems = ref(0)
const saving = ref(false)
const saveError = ref('')
let loadId = 0

/** Bugs: up to 50 most recently updated per search (the API pages them); tasks: the whole board. */
const BUG_PAGE = 50

async function load() {
  const id = ++loadId
  loadState.value = 'loading'
  loadError.value = ''
  try {
    let result
    let total
    if (isBugs.value) {
      const page = await fetchBugs({
        projectId: props.project.id,
        q: query.value.trim(),
        status: status.value,
        assigneeId: assigneeId.value,
        sort: 'updated',
        page: 0,
        size: BUG_PAGE,
      })
      result = page.items
      total = page.totalItems ?? page.items.length
    } else {
      result = taskCandidates(await fetchProjectTasks(props.project.id))
      total = result.length
    }
    if (id !== loadId) return
    candidates.value = result
    totalItems.value = total
    loadState.value = 'success'
  } catch (err) {
    if (id !== loadId) return
    loadError.value = err?.message || 'Something went wrong. Please try again.'
    loadState.value = 'error'
  }
}

// Bugs are searched and filtered on the server (there may be more than one page); tasks are all here.
let searchTimer = null
let resetting = false
watch([query, status, assigneeId], () => {
  if (resetting || !isBugs.value || !props.open) return
  clearTimeout(searchTimer)
  searchTimer = setTimeout(load, 300)
})

watch(
  () => props.open,
  async (open) => {
    clearTimeout(searchTimer)
    // Start clean (also when it opens for the other kind: the last picks were bugs or tasks).
    selected.value = []
    chosen.value = {}
    candidates.value = []
    saveError.value = ''
    if (!open) return
    resetting = true
    query.value = ''
    status.value = ''
    assigneeId.value = ''
    await nextTick() // the filter watcher sees the reset while `resetting`: no second load
    resetting = false
    load()
  },
  { immediate: true },
)

const shown = computed(() =>
  filterCandidates(candidates.value, { query: isBugs.value ? '' : query.value, status: status.value, assigneeId: assigneeId.value }),
)
const linked = computed(() => new Set(props.linkedIds))
/** Picks this search doesn't show (bugs), listed first so nothing is linked unseen; then the results. */
const rows = computed(() => {
  const showing = new Set(shown.value.map((item) => item.id))
  const hidden = selected.value.filter((id) => !showing.has(id)).map((id) => chosen.value[id]).filter(Boolean)
  return [...hidden, ...shown.value]
})
const full = computed(() => selected.value.length >= LINK_BATCH_MAX)

function toggle(item) {
  if (linked.value.has(item.id)) return
  selected.value = toggleSelected(selected.value, item.id)
  if (selected.value.includes(item.id)) chosen.value = { ...chosen.value, [item.id]: item }
}

const confirmLabel = computed(() =>
  selected.value.length ? `Link ${countLabel(selected.value.length, props.mode)}` : 'Link',
)

async function confirm() {
  if (!selected.value.length || saving.value) return
  saving.value = true
  saveError.value = ''
  try {
    const items = await linkMeetingWorkItems(props.meetingId, selected.value)
    emit('linked', { items, count: selected.value.length })
    emit('close')
  } catch (err) {
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

function close() {
  if (!saving.value) emit('close')
}

const person = (id) => (id ? props.usersById[id] ?? null : null)
</script>

<template>
  <BaseDialog :open="open" :title="title" size="lg" :before-close="() => !saving" @close="close">
    <p class="link-work__intro">
      {{
        isBugs
          ? `Issues and bugs of ${project.name} you can see. Linking only connects them to the meeting.`
          : `Tasks and stories of ${project.name}. Linking only connects them to the meeting.`
      }}
    </p>

    <div class="link-work__filters">
      <label class="link-work__search">
        <span class="visually-hidden">Search</span>
        <AppIcon name="search" :size="16" />
        <input
          v-model="query"
          class="form-control"
          type="search"
          :placeholder="isBugs ? 'Search issues and bugs' : 'Search tasks'"
          autocomplete="off"
        />
      </label>
      <label>
        <span class="visually-hidden">Status</span>
        <select v-model="status" class="form-control">
          <option value="">Any status</option>
          <option v-for="option in statuses" :key="option.key" :value="option.key">{{ option.label }}</option>
        </select>
      </label>
      <label>
        <span class="visually-hidden">Assignee</span>
        <select v-model="assigneeId" class="form-control">
          <option value="">Anyone</option>
          <option value="unassigned">Unassigned</option>
          <option v-for="member in members" :key="member.id" :value="member.id">{{ member.name }}</option>
        </select>
      </label>
    </div>

    <div v-if="saveError" class="form-alert" role="alert">
      <AppIcon name="alert" :size="16" />
      <span>{{ saveError }}</span>
    </div>

    <div v-if="loadState === 'loading' || loadState === 'idle'" class="link-work__list" aria-busy="true" aria-label="Loading">
      <span v-for="n in 4" :key="n" class="skeleton" style="height: 52px; border-radius: 8px" />
    </div>
    <StateMessage
      v-else-if="loadState === 'error'"
      variant="error"
      compact
      :title="isBugs ? 'Couldn’t load the issues and bugs' : 'Couldn’t load the tasks'"
      :description="loadError"
      retryable
      @retry="load"
    />
    <StateMessage
      v-else-if="!rows.length"
      compact
      icon="search"
      :title="candidates.length ? 'Nothing matches' : isBugs ? 'No issues or bugs yet' : 'No tasks yet'"
      :description="candidates.length ? 'Try other words or filters.' : ''"
    />
    <ul v-else class="link-work__list" :aria-label="title">
      <li v-for="item in rows" :key="item.id">
        <label class="link-work__item" :class="{ 'is-linked': linked.has(item.id), 'is-selected': selected.includes(item.id) }">
          <input
            type="checkbox"
            :checked="linked.has(item.id) || selected.includes(item.id)"
            :disabled="linked.has(item.id) || saving || (full && !selected.includes(item.id))"
            @change="toggle(item)"
          />
          <TaskTypeIcon :type="isBugs ? 'bug' : item.type" :size="16" />
          <span class="link-work__text">
            <span class="link-work__title">
              <span class="task-key">{{ item.key }}</span>
              {{ item.title }}
            </span>
            <span class="link-work__meta">
              <BaseBadge v-if="isBugs" :tone="getBugStatusMeta(item.status).tone" dot>
                {{ getBugStatusMeta(item.status).label }}
              </BaseBadge>
              <TaskStatusBadge v-else :status="item.status" />
              <BaseBadge v-if="isBugs && item.severity" :tone="getSeverityMeta(item.severity).tone">
                {{ getSeverityMeta(item.severity).label }}
              </BaseBadge>
              <span class="link-work__person">
                <BaseAvatar :user="person(item.assigneeId)" :size="18" decorative />
                {{ person(item.assigneeId)?.name ?? 'Unassigned' }}
              </span>
              <BaseBadge v-if="linked.has(item.id)" tone="teal">Linked</BaseBadge>
            </span>
          </span>
        </label>
      </li>
    </ul>
    <p v-if="loadState === 'success' && isBugs && totalItems > candidates.length" class="link-work__note">
      Showing the {{ candidates.length }} most recently updated of {{ totalItems }}. Search to find others.
    </p>
    <p class="visually-hidden" aria-live="polite">
      {{ loadState === 'success' ? `${shown.length} ${shown.length === 1 ? 'result' : 'results'}` : '' }}
    </p>

    <template #footer>
      <span class="link-work__count" aria-live="polite">
        {{
          selected.length
            ? `${countLabel(selected.length, mode)} selected${selected.length >= LINK_BATCH_MAX ? ' (the most at once)' : ''}`
            : ''
        }}
      </span>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="close">Cancel</button>
      <button type="button" class="btn btn--primary" :disabled="!selected.length || saving" @click="confirm">
        {{ saving ? 'Linking…' : confirmLabel }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.link-work__intro {
  margin-bottom: var(--space-3);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.link-work__filters {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 160px 160px;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.link-work__search {
  position: relative;
  display: flex;
  align-items: center;
}

.link-work__search :deep(svg) {
  position: absolute;
  left: 10px;
  color: var(--color-text-muted);
  pointer-events: none;
}

.link-work__search .form-control {
  padding-left: 34px;
}

.link-work__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.link-work__item {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  min-width: 0;
  min-height: 44px;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  cursor: pointer;
}

.link-work__item input {
  margin-top: 3px;
}

.link-work__item.is-selected {
  border-color: var(--tone-blue-fg);
  background: var(--color-bg-subtle);
}

.link-work__item.is-linked {
  cursor: default;
  opacity: 0.7;
}

.link-work__text {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.link-work__title {
  font-weight: var(--weight-medium);
  overflow-wrap: anywhere;
}

.link-work__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-2);
  font-size: var(--text-sm);
}

.link-work__person {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--color-text-secondary);
}

.link-work__note,
.link-work__count {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.link-work__note {
  margin-top: var(--space-2);
}

.link-work__count {
  margin-right: auto;
}

@media (max-width: 559px) {
  .link-work__filters {
    grid-template-columns: 1fr 1fr;
  }

  .link-work__search {
    grid-column: 1 / -1;
  }
}
</style>
