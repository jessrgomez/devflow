<script setup>
/*
 * Android app: the changes saved on this phone and what became of sending them (Step 8). Opened
 * from the top bar (SyncStatus). Lists each change with its state; the person can send now, retry,
 * discard (asked first; kept 30 days on the phone), and resolve a conflict: the fields this change
 * makes, theirs and the server's side by side (nothing else of the server's record), keeping the
 * server's version or applying the local changes they choose on top of the newest version.
 */
import { computed, nextTick, ref, watch } from 'vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import { getBugStatusMeta, getSeverityMeta } from '@/constants/bugMeta.js'
import { getPriorityMeta, getStatusMeta } from '@/constants/taskMeta.js'
import { conflictRows, resolvedChange, SYNC_STATUS } from '@/offline/syncPlan.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useConfirmStore } from '@/stores/confirmStore.js'
import { useSyncStore } from '@/stores/syncStore.js'
import { formatDateTime, formatRelativeTime } from '@/utils/dates.js'

defineProps({ open: { type: Boolean, default: false } })
const emit = defineEmits(['close'])

const sync = useSyncStore()
const auth = useAuthStore()
const confirm = useConfirmStore()

const STATES = {
  [SYNC_STATUS.PENDING]: { label: 'Waiting', tone: 'neutral', icon: 'clock' },
  [SYNC_STATUS.SYNCING]: { label: 'Sending…', tone: 'blue', icon: 'send' },
  [SYNC_STATUS.FAILED_RETRYABLE]: { label: 'Will retry', tone: 'amber', icon: 'refresh' },
  [SYNC_STATUS.CONFLICT]: { label: 'Conflict', tone: 'red', icon: 'alert' },
  [SYNC_STATUS.BLOCKED_AUTHORIZATION]: { label: 'Access changed', tone: 'orange', icon: 'lock' },
  [SYNC_STATUS.BLOCKED_DEPENDENCY]: { label: 'Waiting for another change', tone: 'amber', icon: 'clock' },
  [SYNC_STATUS.FAILED_PERMANENT]: { label: 'Not accepted', tone: 'red', icon: 'x-circle' },
}

const FIELD_LABELS = {
  title: 'Title',
  description: 'Description',
  priority: 'Priority',
  dueDate: 'Due date',
  storyPoints: 'Story points',
  status: 'Status',
  severity: 'Severity',
  stepsToReproduce: 'Steps to reproduce',
  expectedResult: 'Expected result',
  actualResult: 'Actual result',
  environment: 'Environment',
  browserDevice: 'Browser / device',
}

function stateOf(op) {
  const state = STATES[op.status] ?? STATES[SYNC_STATUS.PENDING]
  if (op.status === SYNC_STATUS.FAILED_RETRYABLE && !op.nextAttemptAt) return { ...state, label: 'Retry needed' }
  return state
}

/** How a change is named: what it is about, never more of the server's record than its key and title. */
function nameOf(op) {
  const title = op.payload?.input?.title ?? op.payload?.changes?.title ?? op.record?.title ?? ''
  if (op.entity === 'test_result') {
    return `Test result (${op.payload.input?.status ?? ''}) for ${op.record?.key ?? 'a test case'}`
  }
  const kind = op.entity === 'bug' ? 'bug' : 'task'
  if (op.operation === 'create') return `New ${kind} “${title}”`
  return `${op.record?.key ?? (kind === 'bug' ? 'A bug' : 'A task')}${op.record?.title ? ` · ${op.record.title}` : ''}`
}

function shown(op, field, value) {
  if (value === null || value === undefined || value === '') return '—'
  if (field === 'status') return (op.entity === 'bug' ? getBugStatusMeta(value) : getStatusMeta(value))?.label ?? value
  if (field === 'priority') return getPriorityMeta(value)?.label ?? value
  if (field === 'severity') return getSeverityMeta(value)?.label ?? value
  return String(value)
}

// Long queues: the first ones, the rest on request (the one a badge opened always shows).
const PAGE = 50
const showAll = ref(false)
const list = computed(() => {
  if (showAll.value || sync.operations.length <= PAGE) return sync.operations
  const first = sync.operations.slice(0, PAGE)
  const focused = sync.operations.find((op) => op.id === sync.focusId)
  return focused && !first.includes(focused) ? [focused, ...first] : first
})

/** The summary line: how many changes are in each state (only the states that have some). */
const countLine = computed(() => {
  const c = sync.counts
  return [
    [c.waiting, 'waiting'],
    [c.syncing, 'sending'],
    [c.retrying, 'will retry'],
    [c.failed, 'failed'],
    [c.conflict, c.conflict === 1 ? 'conflict' : 'conflicts'],
    [c.access, 'blocked by access'],
  ]
    .filter(([n]) => n > 0)
    .map(([n, label]) => `${n} ${label}`)
    .join(' · ')
})

const lastSent = computed(() =>
  sync.lastSentAt ? `${formatDateTime(sync.lastSentAt)} (${formatRelativeTime(sync.lastSentAt)})` : '',
)

/** The last run, in words: complete, partial, or stopped (never "all synchronized" with some left). */
const lastRunLine = computed(() => {
  const run = sync.lastRun
  if (!run || sync.syncing) return ''
  const left = sync.pendingCount
  if (run.sent && !left) return `Last sync: complete. ${run.sent === 1 ? '1 change' : `${run.sent} changes`} sent.`
  if (run.sent) return `Last sync: partly complete. ${run.sent} sent, ${left} still on this phone.`
  if (run.stopped === 'offline') return 'Last sync: the server couldn’t be reached. Nothing was lost; it will be tried again.'
  return ''
})

// Opened from a record's badge: that change, its conflict ready to review.
watch(
  () => [sync.panelOpen, sync.focusId],
  async ([open, id]) => {
    if (!open || !id) return
    const op = sync.operations.find((item) => item.id === id)
    if (op?.status === SYNC_STATUS.CONFLICT) review(op)
    await nextTick()
    document.getElementById(`sync-op-${id}`)?.scrollIntoView({ block: 'nearest' })
  },
)
const reviewing = ref(null) // the operation whose conflict is open
const keep = ref([]) // fields to apply on top of the server's version
const busy = ref(false)

const rows = computed(() => (reviewing.value ? conflictRows(reviewing.value, reviewing.value.conflict) : []))
const canAct = computed(() => !auth.isOffline && !sync.syncing && !busy.value)

function review(op) {
  reviewing.value = op
  // By default, the local value of each field the server didn't change too.
  keep.value = conflictRows(op, op.conflict).filter((row) => !row.conflicting).map((row) => row.field)
}

async function run(work) {
  busy.value = true
  try {
    await work()
  } finally {
    busy.value = false
  }
}

async function keepServer(op) {
  const ok = await confirm.ask({
    title: 'Keep the server’s version?',
    message:
      'Your changes to this record are removed from the list of changes to send. DevFlow keeps a copy on this phone for 30 days.',
    confirmLabel: 'Keep server version',
    cancelLabel: 'Go back',
    tone: 'danger',
  })
  if (!ok) return
  await run(() => sync.discard(op.id, 'kept_server_version'))
  reviewing.value = null
}

async function applySelected(op) {
  const resolution = resolvedChange(op, op.conflict, keep.value)
  if (!resolution) return keepServer(op)
  const dropped = rows.value.filter((row) => !keep.value.includes(row.field)).length
  if (dropped) {
    const ok = await confirm.ask({
      title: 'Apply only the selected changes?',
      message: `${dropped === 1 ? 'One change you made isn’t' : `${dropped} changes you made aren’t`} selected and won’t be sent. DevFlow keeps a copy on this phone for 30 days.`,
      confirmLabel: 'Apply selected',
      cancelLabel: 'Go back',
    })
    if (!ok) return
  }
  await run(() => sync.resolve(op.id, resolution))
  reviewing.value = null
}

async function sendAnyway(op) {
  await run(() => sync.resolve(op.id, { sendAnyway: true }))
  reviewing.value = null
}

async function discard(op) {
  const ok = await confirm.ask({
    title: 'Discard this change?',
    message: 'It won’t be sent to the server. DevFlow keeps a copy on this phone for 30 days.',
    confirmLabel: 'Discard',
    cancelLabel: 'Keep it',
    tone: 'danger',
  })
  if (!ok) return
  await run(() => sync.discard(op.id))
  if (reviewing.value?.id === op.id) reviewing.value = null
}

const canRetry = (op) =>
  [SYNC_STATUS.FAILED_RETRYABLE, SYNC_STATUS.FAILED_PERMANENT, SYNC_STATUS.BLOCKED_AUTHORIZATION, SYNC_STATUS.BLOCKED_DEPENDENCY].includes(op.status)

const summary = computed(() => {
  if (auth.isOffline) return 'You’re offline. These changes are saved on this phone and will be sent once DevFlow can reach the server.'
  if (sync.syncing) return 'DevFlow is securely sending your pending changes to the server.'
  if (!list.value.length) return 'All eligible pending changes have been synchronized successfully.'
  if (sync.conflicts.length) return 'Some records were modified on the server. Review the differences before continuing.'
  if (sync.accessBlocked.length) return 'Your permissions have changed. Some offline operations cannot be synchronized.'
  return 'You have changes saved on this device that have not been synchronized.'
})
</script>

<template>
  <BaseDialog :open="open" title="Changes on this phone" size="lg" @close="emit('close')">
    <div class="sync-panel">
      <div class="sync-panel__summary" role="status">
        <p>{{ summary }}</p>
        <p v-if="sync.syncing && sync.runTotal" class="sync-panel__progress">
          Sending {{ Math.min(sync.runDone, sync.runTotal) }} of {{ sync.runTotal }}…
        </p>
        <p v-if="countLine" class="sync-panel__counts">
          {{ sync.pendingCount === 1 ? '1 change' : `${sync.pendingCount} changes` }} on this phone: {{ countLine }}.
        </p>
        <p v-if="lastRunLine" class="sync-panel__meta">{{ lastRunLine }}</p>
        <p class="sync-panel__meta">
          Last sent to the server: {{ lastSent || 'not yet on this phone' }}.
        </p>
        <p v-if="sync.unreadable" class="sync-panel__error">
          The changes saved on this phone couldn’t be read. Try again, or restart DevFlow.
        </p>
      </div>

      <ul v-if="list.length" class="sync-panel__list">
        <li v-for="op in list" :id="`sync-op-${op.id}`" :key="op.id" class="sync-item" :class="{ 'is-focused': op.id === sync.focusId }">
          <div class="sync-item__head">
            <span class="sync-item__name">{{ nameOf(op) }}</span>
            <BaseBadge :tone="stateOf(op).tone" :icon="stateOf(op).icon">{{ stateOf(op).label }}</BaseBadge>
          </div>
          <p v-if="op.lastError && op.status !== 'pending'" class="sync-item__message">{{ op.lastError }}</p>
          <div v-if="op.status !== 'syncing' || !sync.syncing" class="sync-item__actions">
            <button v-if="op.status === 'conflict'" type="button" class="btn btn--secondary btn--sm" :disabled="!canAct" @click="review(op)">
              Review differences
            </button>
            <button v-if="canRetry(op)" type="button" class="btn btn--secondary btn--sm" :disabled="!canAct" @click="run(() => sync.retry(op.id))">
              Retry
            </button>
            <button v-if="op.status !== 'pending'" type="button" class="btn btn--ghost btn--sm" :disabled="busy || sync.syncing" @click="discard(op)">
              Discard
            </button>
          </div>

          <section v-if="reviewing?.id === op.id" class="sync-conflict" aria-label="Differences">
            <template v-if="op.entity === 'test_result'">
              <p>This test case was edited on the server after you ran it. Send your result anyway, or discard it.</p>
              <div class="sync-item__actions">
                <button type="button" class="btn btn--primary btn--sm" :disabled="!canAct" @click="sendAnyway(op)">Send anyway</button>
                <button type="button" class="btn btn--ghost btn--sm" :disabled="busy" @click="reviewing = null">Cancel</button>
              </div>
            </template>
            <template v-else>
              <p>This record was modified on the server. Choose the changes of yours to apply on top of the server’s version.</p>
              <table class="sync-conflict__table">
                <thead>
                  <tr>
                    <th scope="col">Apply</th>
                    <th scope="col">Field</th>
                    <th scope="col">Yours</th>
                    <th scope="col">Server now</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="row in rows" :key="row.field" :class="{ 'is-conflicting': row.conflicting }">
                    <td>
                      <input
                        v-model="keep"
                        type="checkbox"
                        :value="row.field"
                        :aria-label="`Apply your ${FIELD_LABELS[row.field] ?? row.field}`"
                      />
                    </td>
                    <th scope="row">
                      {{ FIELD_LABELS[row.field] ?? row.field }}
                      <span v-if="row.conflicting" class="sync-conflict__flag">changed on both</span>
                    </th>
                    <td>{{ shown(op, row.field, row.mine) }}</td>
                    <td>{{ shown(op, row.field, row.server) }}</td>
                  </tr>
                </tbody>
              </table>
              <p v-if="op.entity === 'bug' && rows.some((row) => row.field === 'status' && row.conflicting)" class="sync-conflict__note">
                The bug’s status changed on the server, so your workflow steps can only apply from where it is now.
              </p>
              <div class="sync-item__actions">
                <button type="button" class="btn btn--primary btn--sm" :disabled="!canAct || !keep.length" @click="applySelected(op)">
                  Apply selected local changes
                </button>
                <button type="button" class="btn btn--secondary btn--sm" :disabled="busy" @click="keepServer(op)">Keep server version</button>
                <button type="button" class="btn btn--ghost btn--sm" :disabled="busy" @click="reviewing = null">Cancel</button>
              </div>
            </template>
          </section>
        </li>
      </ul>
      <button v-if="!showAll && sync.operations.length > PAGE" type="button" class="btn btn--ghost btn--sm" @click="showAll = true">
        Show all {{ sync.operations.length }} changes
      </button>
    </div>

    <template #footer>
      <button type="button" class="btn btn--secondary" @click="emit('close')">Close</button>
      <button
        type="button"
        class="btn btn--primary"
        :disabled="!canAct || !list.length"
        @click="run(() => sync.sync({ manual: true }))"
      >
        {{ sync.syncing ? 'Syncing…' : 'Sync now' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.sync-panel {
  display: grid;
  gap: var(--space-4);
}

.sync-panel__summary p {
  margin: 0;
  color: var(--color-text-muted);
}

.sync-panel__progress {
  margin-top: var(--space-1);
  font-weight: var(--weight-medium);
}

.sync-panel__counts,
.sync-panel__meta {
  margin-top: var(--space-1);
  font-size: var(--text-sm);
}

.sync-item.is-focused {
  border-color: var(--color-primary-600);
}

.sync-panel__error {
  margin-top: var(--space-2);
  color: var(--tone-red-fg);
}

.sync-panel__list {
  display: grid;
  gap: var(--space-3);
  margin: 0;
  padding: 0;
  list-style: none;
}

.sync-item {
  display: grid;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.sync-item__head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.sync-item__name {
  min-width: 0;
  font-weight: var(--weight-medium);
  overflow-wrap: anywhere;
}

.sync-item__message {
  margin: 0;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.sync-item__actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.sync-conflict {
  display: grid;
  gap: var(--space-3);
  padding-top: var(--space-2);
  border-top: 1px solid var(--color-border);
}

.sync-conflict p {
  margin: 0;
  font-size: var(--text-sm);
}

.sync-conflict__table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--text-sm);
  table-layout: fixed;
}

.sync-conflict__table th,
.sync-conflict__table td {
  padding: var(--space-2);
  border-bottom: 1px solid var(--color-border);
  text-align: left;
  vertical-align: top;
  overflow-wrap: anywhere;
}

.sync-conflict__table thead th:first-child {
  width: 56px;
}

.sync-conflict__table tr.is-conflicting th[scope='row'] {
  color: var(--tone-red-fg);
}

.sync-conflict__flag {
  display: block;
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
}

.sync-conflict__note {
  color: var(--color-text-muted);
}
</style>
