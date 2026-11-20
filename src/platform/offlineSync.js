/*
 * Android app: sending the changes made offline to the server (Step 8). Imported only in the app
 * (stores/syncStore.js). The rules are in offline/syncPlan.js; this runs them:
 *
 * - One run at a time (syncStore), for the person signed in. Before every request: still that
 *   person, on the same sign-in (isCurrent), or the run stops; a request is never sent with
 *   someone else's token.
 * - Operations left 'syncing' by an app that stopped go back to 'pending' first. Each operation is
 *   marked 'syncing', and each request is kept (progress) before it's sent, so after a crash the
 *   same request goes again, with the same Idempotency-Key, and the server answers it once.
 * - Drafts first: an operation that refers to one waits until the server has it (its id is then
 *   swapped in, in the transaction that keeps the answer); if it couldn't be sent, it's
 *   blocked_dependency, never sent with a local id.
 * - Every answer is kept in one transaction with the progress, and the operation is deleted only
 *   with its last answer. No answer (offline, timeout, 5xx, 429): retried later with backoff, and
 *   the run stops. The sign-in ended (401): the run stops. Anything else the server refused
 *   stays, marked (conflict, blocked_authorization, failed_permanent), for the person to decide.
 *
 * Every read and write of local data goes through offlineSession.withLocalData (in order with
 * signing in and out); requests go through the API services, never while local data is held.
 */
import { BUG_ENTITY, cachedBug } from '@/offline/bugChanges.js'
import { TEST_RESULT_ENTITY } from '@/offline/qaChanges.js'
import { OPERATIONS, TASK_ENTITY } from '@/offline/taskChanges.js'
import {
  DISCARD_KEEP_MS,
  MAX_REBASES,
  REQUEST_TIMEOUT_MS,
  SYNC_MESSAGES,
  SYNC_STATUS,
  SyncPlanError,
  alreadyDone,
  blockingRefs,
  buildRequest,
  classifyFailure,
  conflictingFields,
  isDue,
  localRefs,
  nextAttemptAt,
  planSteps,
  readAnswer,
  rewriteRefs,
  syncOrder,
} from '@/offline/syncPlan.js'
import * as bugService from '@/services/bugService.js'
import * as qaService from '@/services/qaService.js'
import * as taskService from '@/services/taskService.js'
import { withLocalData } from './offlineSession.js'

const DEFAULT_SERVICES = {
  createTask: taskService.createTask,
  updateTask: taskService.updateTask,
  fetchTask: taskService.fetchTask,
  createBug: bugService.createBug,
  updateBug: bugService.updateBug,
  transitionBug: bugService.transitionBug,
  fetchBug: bugService.fetchBug,
  recordTestResult: qaService.recordTestResult,
}

/** sync_state entry: when changes last reached the server. */
const LAST_SENT = 'changes_sent'

/** The run stopped before the end:'offline' (no answer), 'session' (signed out), 'signed_out', 'local'. */
class Stop extends Error {
  constructor(reason, cause) {
    super(reason)
    this.reason = reason
    this.cause = cause
  }
}

/**
 * @param {object} [deps]  for tests: services (the API calls), withData (withLocalData), now, random
 */
export function createSyncRunner({ services = DEFAULT_SERVICES, withData = withLocalData, now = () => Date.now(), random = Math.random } = {}) {
  /**
   * Sends what's due. Resolves to { sent, conflicts, blocked, failed, stopped } (stopped: null,
   * or why the run ended early).
   *
   * @param {object} args
   * @param {string} args.userId
   * @param {() => boolean} args.isCurrent  still this person, on the same sign-in
   * @param {(op) => string} args.denial  why the person may not send it, from what the server last said ('' if they may)
   * @param {boolean} [args.manual]  the person asked (Sync now): retryable failures are tried now too
   * @param {boolean} [args.retryNow]  just back online, or back in the app: retryable failures are tried now too
   * @param {(op) => void} [args.onOperation]  called before each operation is sent (progress)
   */
  async function run({ userId, isCurrent, denial = () => '', manual = false, retryNow = false, onOperation = () => {} }) {
    const data = (work) => withData(userId, work, isCurrent)
    const summary = { sent: 0, conflicts: 0, blocked: 0, failed: 0, stopped: null }
    // stillCurrent: a request renewed after a 401 is sent again only for this same person (http.js).
    const opts = (request) => ({ headers: request.headers, timeoutMs: REQUEST_TIMEOUT_MS, requireJson: true, stillCurrent: isCurrent })
    const guard = () => {
      if (!isCurrent()) throw new Stop('signed_out')
    }

    async function send(op, step, request) {
      guard()
      const options = opts(request)
      if (op.entity === TASK_ENTITY) {
        if (step.kind === 'create') return services.createTask(request.target, request.body, options)
        return services.updateTask(request.target, request.body, options)
      }
      if (op.entity === BUG_ENTITY) {
        if (step.kind === 'create') return services.createBug(request.target, request.body, options)
        if (step.kind === 'patch') return services.updateBug(request.target, request.body, options)
        return services.transitionBug(request.target, request.body, options)
      }
      return services.recordTestResult(request.target, request.body, options)
    }

    /** The record as the server has it now (for a bug, or a task whose version wasn't known). */
    async function currentOf(op, bugKey) {
      guard()
      const options = { timeoutMs: REQUEST_TIMEOUT_MS, requireJson: true, stillCurrent: isCurrent }
      return op.entity === BUG_ENTITY ? services.fetchBug(bugKey, options) : services.fetchTask(op.entityId, options)
    }

    const mark = (op, fields) => data((local) => local.updateSync(op.id, fields))

    async function fail(op, failure, error) {
      const attempts = op.attempts + 1
      const base = { attempts, lastError: failure.message, lastErrorCode: error?.code ?? null }
      switch (failure.kind) {
        case 'transient':
          await mark(op, {
            ...base,
            status: SYNC_STATUS.FAILED_RETRYABLE,
            // No answer at all doesn't count against the tries: the phone was out of reach.
            nextAttemptAt: nextAttemptAt(attempts, { retryAfter: failure.retryAfter, now: now(), random, limited: error?.status !== 0 }),
          })
          summary.failed += 1
          if (failure.stopsRun) throw new Stop('offline', error)
          return // this change's own failure: the next one goes
        case 'session':
          // Not this change's fault: it waits for the person to sign in again.
          await mark(op, { status: SYNC_STATUS.PENDING }).catch(() => {})
          throw new Stop('session', error)
        case 'authorization':
          await mark(op, { ...base, status: SYNC_STATUS.BLOCKED_AUTHORIZATION, nextAttemptAt: null })
          summary.blocked += 1
          return
        case 'dependency':
          await mark(op, { ...base, attempts: op.attempts, status: SYNC_STATUS.BLOCKED_DEPENDENCY })
          summary.blocked += 1
          return
        case 'local':
          throw new Stop(error?.code === 'signed_out' ? 'signed_out' : 'local', error)
        default:
          await mark(op, { ...base, status: SYNC_STATUS.FAILED_PERMANENT, nextAttemptAt: null })
          summary.failed += 1
      }
    }

    async function conflict(op, current, message = SYNC_MESSAGES.conflict) {
      await mark(op, {
        status: SYNC_STATUS.CONFLICT,
        attempts: op.attempts + 1,
        nextAttemptAt: null,
        conflict: current ?? null,
        lastError: message,
        lastErrorCode: 'version_conflict',
      })
      summary.conflicts += 1
    }

    /** Sends one operation's remaining steps. Resolves to whether it was sent completely. */
    async function sendOperation(op) {
      const steps = planSteps(op)
      let progress = { round: 0, steps: [], done: 0, known: {}, ...op.progress }
      await mark(op, { status: SYNC_STATUS.SYNCING })
      if (steps.length === 0 || progress.done >= steps.length) {
        await data((local) => local.recordStep(op.id, { progress, done: true }))
        return true
      }

      // What the requests need: a bug's key, and the drafts it refers to, as the server has them.
      const resolved = new Map()
      const refs = localRefs(op)
      const bugKey = op.entity === BUG_ENTITY && op.operation === OPERATIONS.UPDATE
        ? progress.bugKey ?? (await data(async (local) => (await local.get('bugs', op.entityId))?.key ?? (await local.get('tasks', op.entityId))?.key ?? null))
        : null
      await data(async (local) => {
        for (const ref of refs) {
          const mapped = await local.serverIdOf(ref.localId)
          if (mapped) resolved.set(ref.localId, mapped.serverId)
        }
      })
      const target = (step) => {
        if (step.kind === 'create') return op.entity === TEST_RESULT_ENTITY ? op.payload.testCaseId : op.payload.projectId ?? op.projectId
        if (op.entity === BUG_ENTITY) return bugKey
        return op.entityId
      }

      // The server's record as last seen, once it's newer than anything this operation sent (a step
      // already there is then skipped, not sent again).
      let current = null
      // A bug, or a task whose version the phone didn't have: compare with the server's record first.
      let version = progress.version ?? (Number.isInteger(op.baseVersion) ? op.baseVersion : undefined)
      if (op.operation === OPERATIONS.UPDATE && version === undefined) {
        if (op.entity === BUG_ENTITY && !bugKey) throw new SyncPlanError('not_on_phone', SYNC_MESSAGES.notOnPhone)
        current = await currentOf(op, bugKey)
        if (conflictingFields({ ...op, progress }, current, progress.known).length) {
          await conflict(op, current)
          return false
        }
        version = Number.isInteger(current?.version) ? current.version : null
        progress = { ...progress, version, bugKey }
        await mark(op, { progress })
      }

      let rebases = 0
      for (let index = progress.done; index < steps.length; index += 1) {
        const step = steps[index]
        let request = progress.steps[index]
        if (!request && alreadyDone(op, step, current)) {
          // Someone made the same change meanwhile: nothing to send for this step.
          const known = readAnswer(op, step, { ...current, id: current.id ?? op.entityId }, progress.known).known
          progress = { ...progress, done: index + 1, known, steps: [...progress.steps.slice(0, index), { skipped: true }] }
          if (index + 1 === steps.length) await data((local) => local.recordStep(op.id, { progress, done: true }))
          else await mark(op, { progress })
          continue
        }
        if (!request) {
          // With the progress as it is now: after a rebase, a new round (new keys).
          const built = buildRequest({ ...op, progress }, step, index, { version, bugKey, resolve: (id) => resolved.get(id) ?? null })
          request = { ...built, target: target(step) }
          progress = { ...progress, steps: [...progress.steps.slice(0, index), request] }
          await mark(op, { progress }) // kept before it's sent: a retry sends exactly this
        }
        let answer
        try {
          answer = await send(op, step, request)
        } catch (error) {
          const failure = classifyFailure(error)
          if (failure.kind !== 'conflict') {
            await fail({ ...op, progress }, failure, error)
            return false
          }
          if (op.entity === TEST_RESULT_ENTITY) {
            await conflict(op, error.current, SYNC_MESSAGES.testCaseChanged)
            return false
          }
          current = error.current ?? (await currentOf(op, bugKey))
          if (conflictingFields({ ...op, progress }, current, progress.known).length || rebases >= MAX_REBASES) {
            await conflict(op, current)
            return false
          }
          // Changed on the server, but nothing this change touches: on top of the newest version.
          rebases += 1
          version = Number.isInteger(current?.version) ? current.version : null
          progress = { ...progress, round: progress.round + 1, version, steps: progress.steps.slice(0, index) }
          await mark(op, { progress })
          index -= 1
          continue
        }
        const read = readAnswer(op, step, answer, progress.known)
        current = op.entity === TEST_RESULT_ENTITY ? null : answer
        version = read.version ?? version
        progress = { ...progress, done: index + 1, known: read.known, version }
        const records = read.records.map(({ name, record, full }) => ({
          name,
          record,
          merge: full ? (existing, incoming) => cachedBug(existing, incoming, { full: true }) : null,
        }))
        const { mapping } = read
        await data((local) =>
          local.recordStep(op.id, {
            progress,
            records,
            done: index + 1 === steps.length,
            mapping,
            rewrite: mapping ? (other) => rewriteRefs(other, mapping.localId, mapping.serverId) : null,
          }),
        )
      }
      return true
    }

    let active = null
    try {
      const operations = await data(async (local) => {
        await local.resetInterrupted()
        await local.pruneDiscarded(new Date(now() - DISCARD_KEEP_MS).toISOString())
        return local.pendingOperations()
      })
      const { order, cyclic } = syncOrder(operations)
      for (const listed of order) {
        guard()
        const op = await data((local) => local.pendingOperation(listed.id)) // as it is now (references swapped in)
        if (!op || !isDue(op, { now: now(), manual, retryNow })) continue
        if (cyclic.has(op.id)) {
          await fail(op, { kind: 'dependency', message: SYNC_MESSAGES.dependencyCycle })
          continue
        }
        // A draft it sends the id of: the server must have it. Prerequisites come first in `order`.
        // One still waiting its turn (backing off) just holds this one back, unmarked; one that
        // can't be sent (refused, blocked) blocks it; one in neither place is gone (discarded).
        const blocker = await data(async (local) => {
          for (const ref of blockingRefs(op)) {
            if (await local.serverIdOf(ref.localId)) continue
            const prerequisite = await local.pendingOperation(operations.find((other) => other.entityId === ref.localId)?.id ?? '')
            if (prerequisite && [SYNC_STATUS.PENDING, SYNC_STATUS.FAILED_RETRYABLE, SYNC_STATUS.SYNCING].includes(prerequisite.status)) {
              return { wait: true }
            }
            const what = ref.entity === BUG_ENTITY ? 'a bug report saved on this phone' : 'a record saved on this phone'
            return { message: prerequisite ? SYNC_MESSAGES.dependencyFailed(what) : SYNC_MESSAGES.dependencyMissing }
          }
          return null
        })
        if (blocker?.wait) continue
        if (blocker) {
          await fail(op, { kind: 'dependency', message: blocker.message })
          continue
        }
        const refused = denial(op)
        if (refused) {
          await fail(op, { kind: 'authorization', message: refused })
          continue
        }
        onOperation(op)
        active = op
        try {
          if (await sendOperation(op)) summary.sent += 1
        } catch (error) {
          if (error instanceof Stop) throw error
          await fail(op, classifyFailure(error), error)
        }
        active = null
      }
    } catch (error) {
      // The run stopped mid-change: it waits as pending again (what it prepared stays, same keys).
      if (active) await data((local) => local.resetInterrupted()).catch(() => {})
      if (!(error instanceof Stop)) {
        if (error?.code === 'signed_out') summary.stopped = 'signed_out'
        else {
          summary.stopped = 'local'
          console.warn('Sync stopped:', error?.code ?? '', error?.message ?? error)
        }
      } else {
        summary.stopped = error.reason
        if (error.reason === 'local') console.warn('Sync stopped:', error.cause?.code ?? '', error.cause?.message ?? error.cause)
      }
    }
    // When changes last reached the server (Step 9: the Sync panel, after a restart too).
    if (summary.sent > 0) {
      await data((local) => local.setSyncState(LAST_SENT, { syncedAt: new Date(now()).toISOString() })).catch(() => {})
    }
    return summary
  }

  return { run }
}

/**
 * The phone's queue for the Sync panel: every operation (with its kept record's key and title, so
 * it can be named), and the drafts the server now has.
 */
export function readSyncQueue(userId, isCurrent, { resetInterrupted = false } = {}) {
  return withLocalData(
    userId,
    async (local) => {
      if (resetInterrupted) await local.resetInterrupted() // only when no run is going (syncStore)
      const operations = await local.pendingOperations()
      const named = []
      for (const op of operations) {
        let record = null
        if (op.operation === OPERATIONS.UPDATE) record = (await local.get(op.entity === BUG_ENTITY ? 'bugs' : 'tasks', op.entityId)) ?? null
        if (op.entity === TEST_RESULT_ENTITY) record = await local.get('test_cases', op.payload.testCaseId)
        named.push({ ...op, record: record ? { key: record.key ?? null, title: record.title ?? null } : null })
      }
      const sent = await local.getSyncState(LAST_SENT)
      return { operations: named, mappings: await local.idMappings(), lastSentAt: sent?.syncedAt ?? null }
    },
    isCurrent,
  )
}

/** The person kept the server's version (or dropped a change the server can't take). */
export function discardChange(userId, operationId, reason, isCurrent) {
  return withLocalData(userId, (local) => local.discardOperation(operationId, reason), isCurrent)
}

/** The person asked to try a change again. */
export function retryChange(userId, operationId, isCurrent) {
  return withLocalData(userId, (local) => local.retryOperation(operationId), isCurrent)
}

/** A conflict resolved: see localRepository.resolveOperation. */
export function resolveChange(userId, operationId, resolution, isCurrent) {
  return withLocalData(userId, (local) => local.resolveOperation(operationId, resolution), isCurrent)
}
