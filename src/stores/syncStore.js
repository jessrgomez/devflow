/*
 * Sending the changes made offline (Android app, Step 8): when, and what the person sees.
 * In a browser nothing here does anything (no queue).
 *
 *   const sync = useSyncStore()
 *   sync.start()            // once, from AppLayout: sends after reconnecting and on app resume
 *   sync.sync({ manual })   // Sync now (manual: failed changes are tried again now too)
 *
 * - One run at a time: a trigger while a run is going joins it (no second worker).
 * - A run only starts online, signed in, not signing out. It first asks the server again (the
 *   session, then the workspace: permissions, projects), and sends only what the person may still
 *   do as far as the server just said; the server checks each change anyway.
 * - Each request is sent only while the same person is signed in on the same sign-in (isCurrent).
 * - The DEV and UAT apps first check the server is their environment's (serverIdentity.js): if not,
 *   nothing is sent and every change stays on the phone, untouched.
 * - After a run that sent something, every page reloads what it shows (live resync), and a draft
 *   whose page is open moves to the server's key (AppLayout).
 * - Failed retryable changes are tried again when due (backoff), while the app is online and open.
 */
import { defineStore } from 'pinia'
import { computed, ref, shallowRef, watch } from 'vue'
import { needsAttention, requiredPermission, SYNC_MESSAGES, SYNC_STATUS } from '@/offline/syncPlan.js'
import { isNativeApp } from '@/platform/platform.js'
import { useAuthStore } from './authStore.js'
import { useLiveStore } from './liveStore.js'
import { useToastStore } from './toastStore.js'
import { useWorkspaceStore } from './workspaceStore.js'

// Loaded once, only in the app (a separate chunk); concurrent callers share the one import.
let nativeModule = null
let deviceModule = null
const loadNative = () => (nativeModule ??= import('@/platform/offlineSync.js'))
const loadDevice = () => (deviceModule ??= import('@/platform/deviceSession.js'))

export const useSyncStore = defineStore('sync', () => {
  const auth = useAuthStore()
  const workspace = useWorkspaceStore()
  const toast = useToastStore()
  const enabled = isNativeApp()

  /** The queue as last read: every change on the phone, with its state. */
  const operations = shallowRef([])
  /** Drafts the server now has: [{ localId, entity, serverId, serverKey }]. */
  const mappings = shallowRef([])
  const syncing = ref(false)
  /** The operation being sent now (for "Sending 2 of 5"), and how many the run started with. */
  const current = ref(null)
  const runTotal = ref(0)
  const runDone = ref(0)
  /** The last run's outcome ({ sent, conflicts, blocked, failed, stopped }) and when it ended. */
  const lastRun = ref(null)
  const lastSyncedAt = ref(null)
  /** When changes last reached the server (kept on the phone: survives a restart). */
  const lastSentAt = ref(null)
  /** The queue couldn't be read. */
  const unreadable = ref(false)
  /** The Sync panel (Step 9: a record's badge opens it at its change, `focusId`). */
  const panelOpen = ref(false)
  const focusId = ref(null)

  let running = null
  let rerun = null
  let reads = 0 // queue reads started, so an older one finishing last never overwrites a newer one
  let started = false
  let retryTimer = null
  let runner = null

  const pendingCount = computed(() => operations.value.length)
  const attention = computed(() => operations.value.filter(needsAttention))
  const conflicts = computed(() => operations.value.filter((op) => op.status === SYNC_STATUS.CONFLICT))
  const accessBlocked = computed(() => operations.value.filter((op) => op.status === SYNC_STATUS.BLOCKED_AUTHORIZATION))
  /** How many changes are in each state (the panel's summary). */
  const counts = computed(() => {
    const result = { waiting: 0, syncing: 0, retrying: 0, failed: 0, conflict: 0, access: 0 }
    for (const op of operations.value) {
      if (op.status === SYNC_STATUS.SYNCING) result.syncing += 1
      else if (op.status === SYNC_STATUS.CONFLICT) result.conflict += 1
      else if (op.status === SYNC_STATUS.BLOCKED_AUTHORIZATION) result.access += 1
      else if (op.status === SYNC_STATUS.FAILED_PERMANENT || needsAttention(op)) result.failed += 1
      else if (op.status === SYNC_STATUS.FAILED_RETRYABLE) result.retrying += 1
      else result.waiting += 1
    }
    return result
  })
  /** Each record's change by its id (the records' badges look theirs up here: one source of truth). */
  const byEntity = computed(() => new Map(operations.value.map((op) => [op.entityId, op])))

  /** Opens the Sync panel, at one change if given. */
  function openPanel(operationId = null) {
    focusId.value = operationId
    panelOpen.value = true
  }

  /**
   * What the top bar shows: 'offline' | 'syncing' | 'conflict' | 'access' | 'failed' | 'pending' |
   * 'synced' | 'idle' (nothing on the phone, nothing sent in this run of the app).
   */
  const indicator = computed(() => {
    if (!enabled || !auth.isSignedIn) return 'idle'
    if (syncing.value) return 'syncing'
    if (auth.isOffline) return pendingCount.value ? 'offline' : 'idle'
    if (unreadable.value) return 'failed'
    if (conflicts.value.length) return 'conflict'
    if (accessBlocked.value.length) return 'access'
    if (attention.value.length) return 'failed'
    if (pendingCount.value) return 'pending'
    return lastSyncedAt.value ? 'synced' : 'idle'
  })

  /** Reads the phone's queue again. */
  async function refresh() {
    const userId = auth.user?.id
    if (!enabled || !userId) {
      operations.value = []
      mappings.value = []
      return
    }
    try {
      const native = await loadNative()
      // Numbered as it reaches the phone's database (reads run there in order): the last one decides.
      const read = ++reads
      // No run going: a change left "syncing" (a run that stopped, the app closed) waits again.
      const queue = await native.readSyncQueue(userId, () => auth.user?.id === userId, { resetInterrupted: !running })
      if (read !== reads) return // a newer read (e.g. after another save) is on its way: it decides
      operations.value = queue.operations
      mappings.value = queue.mappings
      lastSentAt.value = queue.lastSentAt ?? null
      unreadable.value = false
    } catch (error) {
      if (error?.code === 'signed_out') return
      unreadable.value = true
      console.warn('Sync: the changes on this phone couldn’t be read:', error?.code ?? '', error?.message ?? error)
    }
    scheduleRetry()
  }

  /** Why this change may not be sent, as far as the server last said ('' if it may). */
  function denial(op) {
    if (!op.projectId) return '' // the server decides
    if (!workspace.projectsById[op.projectId]) return SYNC_MESSAGES.noProject
    const permission = requiredPermission(op)
    if (permission && !auth.canIn(op.projectId, permission)) return SYNC_MESSAGES.noPermission
    return ''
  }

  const canRun = () => enabled && auth.isSignedIn && !auth.isOffline && !auth.signingOut

  /**
   * Sends what's due; resolves to the run's outcome (or null if it couldn't start). A trigger while
   * a run is going joins it, and one more run follows it (the run may be ending: the person signed
   * in again, the network came back meanwhile). `retryNow`: just back online or in the app, so
   * changes waiting out a backoff go now too.
   */
  function sync({ manual = false, retryNow = false } = {}) {
    if (running) {
      rerun = { manual: Boolean(rerun?.manual || manual), retryNow: Boolean(rerun?.retryNow || retryNow) }
      return running
    }
    if (!canRun()) return Promise.resolve(null)
    running = (async () => {
      syncing.value = true
      try {
        // Online and still signed in? Then what the server says now about access: the workspace is
        // waited for (at start-up it's still loading), and a run never decides on one not loaded.
        // The server first (DEV/UAT apps): no token goes to another environment's server.
        const device = (await loadDevice()).deviceSession
        await device.verifyServer()
        await auth.ensureSessionChecked({ maxAgeMs: manual ? 0 : 30_000 })
        if (!canRun()) return null
        await workspace.ensureLoaded().catch(() => {})
        await workspace.refreshAccess({ minIntervalMs: manual ? 0 : 30_000 }).catch(() => {})
        if (!canRun()) return null
        const userId = auth.user.id
        if (workspace.status !== 'ready' || workspace.loadedFor !== userId) {
          if (manual) toast.error('DevFlow couldn’t load your projects and permissions, so nothing was sent. Try again.')
          return null
        }
        const generation = device.signInGeneration()
        const isCurrent = () =>
          auth.isSignedIn && auth.user?.id === userId && !auth.isOffline && !auth.signingOut && device.signInGeneration() === generation
        await refresh()
        const blockedBefore = accessBlocked.value.length
        runTotal.value = operations.value.length
        runDone.value = 0
        runner ??= (await loadNative()).createSyncRunner()
        const summary = await runner.run({
          userId,
          isCurrent,
          denial,
          manual,
          retryNow,
          onOperation: (op) => {
            current.value = op
            runDone.value += 1
          },
        })
        lastRun.value = summary
        await refresh()
        if (summary.sent > 0) {
          lastSyncedAt.value = Date.now()
          useLiveStore().resync() // every page reloads what it shows, with the server's records
        }
        report(summary, manual, { newlyBlocked: accessBlocked.value.length > blockedBefore })
        return summary
      } catch (error) {
        console.warn('Sync failed:', error?.code ?? '', error?.message ?? error)
        // Wrong environment's server: said every time, not only for Sync now (the changes wait).
        if (error?.code === 'environment_mismatch') toast.error(error.message)
        else if (manual) toast.error('Couldn’t send your changes. They stay on this phone; try again.')
        return null
      } finally {
        current.value = null
        syncing.value = false
        running = null
        const again = rerun
        rerun = null
        if (again && canRun()) sync(again)
      }
    })()
    return running
  }

  /**
   * One toast per run, for what the run changed (Step 9): ongoing states are the top bar's and the
   * panel's to show, so a run that only finds them as they were says nothing (no repeats).
   */
  function report(summary, manual, { newlyBlocked = false } = {}) {
    const left = pendingCount.value
    const sent = summary.sent === 1 ? '1 change was sent' : `${summary.sent} changes were sent`
    if (summary.stopped === 'offline') {
      if (summary.sent) toast.info(`${sent}. The server stopped answering; the rest will be sent later.`)
      else if (manual) toast.info('The server couldn’t be reached. Your changes stay on this phone and will be sent later.')
      return
    }
    if (summary.stopped === 'local' || (summary.stopped === 'signed_out' && manual)) {
      toast.error('Sending stopped before the end. Your changes stay on this phone; try again.')
      return
    }
    if (summary.conflicts) toast.error(SYNC_MESSAGES.conflict)
    else if (newlyBlocked) toast.error('Your access has changed. Some offline operations cannot be synchronized.')
    if (summary.sent && left === 0) toast.success('All eligible pending changes have been synchronized successfully.')
    else if (summary.sent) toast.info(`${sent} (partly synchronized). ${left === 1 ? '1 change is' : `${left} changes are`} still on this phone.`)
    else if (manual && left === 0) toast.success('Nothing to send: everything is up to date.')
    else if (manual && !summary.conflicts && !newlyBlocked) {
      toast.info(`${left === 1 ? '1 change needs' : `${left} changes need`} your attention before it can be sent.`)
    }
  }

  /** Tries the next failed retryable change when it's due (one timer, while online). */
  function scheduleRetry() {
    clearTimeout(retryTimer)
    retryTimer = null
    if (!canRun()) return
    const due = operations.value
      .filter((op) => op.status === SYNC_STATUS.FAILED_RETRYABLE && op.nextAttemptAt)
      .map((op) => Date.parse(op.nextAttemptAt))
      .filter((time) => !Number.isNaN(time))
    if (!due.length) return
    const wait = Math.max(5000, Math.min(...due) - Date.now())
    retryTimer = setTimeout(() => sync(), Math.min(wait, 10 * 60_000))
  }

  // ---------- What the person decides (Sync panel) ----------

  const isCurrentFor = (userId) => () => auth.user?.id === userId

  async function act(work) {
    const userId = auth.user?.id
    if (!enabled || !userId) return
    await work(await loadNative(), userId, isCurrentFor(userId))
    await refresh()
  }

  /** Try a change again now (and send what's due). */
  async function retry(operationId) {
    await act((native, userId, isCurrent) => native.retryChange(userId, operationId, isCurrent))
    return sync({ manual: true })
  }

  /** Drop a change (confirmed by the person); it's kept 30 days in case it was a mistake. */
  async function discard(operationId, reason = 'discarded') {
    await act((native, userId, isCurrent) => native.discardChange(userId, operationId, reason, isCurrent))
    useLiveStore().resync()
  }

  /**
   * A conflict resolved: `resolution` is { payload, baseVersion } (syncPlan.resolvedChange) for an
   * update, or { sendAnyway: true } for a result. Then sent again.
   */
  async function resolve(operationId, resolution) {
    const op = operations.value.find((item) => item.id === operationId)
    if (!op) return null
    const round = (op.progress?.round ?? 0) + 1
    const progress = resolution.sendAnyway ? { round, sendAnyway: true } : { round }
    await act((native, userId, isCurrent) =>
      native.resolveChange(userId, operationId, { payload: resolution.payload ?? null, baseVersion: resolution.baseVersion ?? null, progress }, isCurrent),
    )
    return sync({ manual: true })
  }

  /** Once (AppLayout): sends after reconnecting, on app resume, and what's left from before. */
  function start() {
    if (!enabled || started) return
    started = true
    watch(
      () => [auth.isSignedIn, auth.isOffline, auth.user?.id],
      ([signedIn, offline], previous) => {
        if (!signedIn) {
          clearTimeout(retryTimer)
          operations.value = []
          mappings.value = []
          lastSyncedAt.value = null
          lastSentAt.value = null
          panelOpen.value = false
          return
        }
        if (offline) {
          clearTimeout(retryTimer)
          refresh()
          return
        }
        // Online: just signed in, opened online, or back online.
        if (!previous || previous[1] !== offline || previous[2] !== auth.user?.id) sync({ retryNow: true })
      },
      { immediate: true },
    )
    window.addEventListener('devflow:resume', () => {
      if (canRun()) sync({ retryNow: true })
    })
  }

  return {
    enabled,
    operations,
    mappings,
    syncing,
    current,
    runTotal,
    runDone,
    lastRun,
    lastSyncedAt,
    lastSentAt,
    unreadable,
    panelOpen,
    focusId,
    counts,
    byEntity,
    openPanel,
    pendingCount,
    attention,
    conflicts,
    accessBlocked,
    indicator,
    refresh,
    sync,
    retry,
    discard,
    resolve,
    start,
  }
})
