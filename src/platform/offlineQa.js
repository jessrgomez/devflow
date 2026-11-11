/*
 * Android app: the QA Center on this phone (Step 7). Imported only in the app (composables/useLocalQa.js).
 *
 * - Online: a project's QA data as the server sent it (test cases, results, tasks: whole lists)
 *   replaces the copy kept, all at once; what changed on the phone waits in the queue.
 * - Offline: it is read back, with the results recorded on the phone on top (offline/qaChanges.js).
 * - A result recorded offline goes only into the pending-operations queue, with the bug report it
 *   hands off to, if any, in the same transaction; nothing is sent (Step 8).
 *
 * Everything runs through offlineSession.withLocalData: one step at a time, in order with signing
 * in and out, and never for someone who isn't signed in any more. `isCurrent` says whether
 * `userId` is still the person signed in when the step runs.
 */
import { LocalDatabaseError } from '@/offline/database.js'
import { BUG_ENTITY } from '@/offline/bugChanges.js'
import { QA_SYNC, TEST_RESULT_ENTITY, localResults, resultOperations } from '@/offline/qaChanges.js'
import { newDraftId } from '@/offline/taskChanges.js'
import { withLocalData } from './offlineSession.js'

// A late answer (a slow request) never replaces newer data kept.
const newer = (existing, incoming) =>
  existing?.updatedAt && incoming.updatedAt && incoming.updatedAt < existing.updatedAt ? existing : incoming
const asSent = (existing, incoming) => incoming // results never change once recorded

/**
 * Online: keeps a project's QA data, the server's whole lists, replacing what was kept for it.
 * `since`: when they were asked for (ISO time). Resolves to when they were kept.
 */
export function cacheProjectQa(userId, projectId, { testCases, results, tasks }, { since = null } = {}, isCurrent) {
  return withLocalData(
    userId,
    (local) =>
      local.mergeRecordSets(
        [
          { name: 'test_cases', records: testCases, merge: newer },
          { name: 'test_results', records: results, merge: asSent },
          { name: 'tasks', records: tasks, merge: newer },
        ],
        { complete: { projectIds: [projectId], syncEntity: QA_SYNC, since } },
      ),
    isCurrent,
  )
}

/**
 * Offline: { testCases, results, tasks, operations, cachedAt }: the project's QA data as last kept,
 * every change waiting to be sent, and when the data was kept (null if never).
 */
export function readProjectQa(userId, projectId, isCurrent) {
  return withLocalData(
    userId,
    async (local) => {
      const synced = await local.getSyncState(QA_SYNC, projectId)
      return {
        testCases: await local.list('test_cases', { projectId }),
        results: await local.list('test_results', { projectId }),
        tasks: await local.list('tasks', { projectId }),
        operations: await local.pendingOperations(),
        cachedAt: synced?.syncedAt ?? null,
      }
    },
    isCurrent,
  )
}

/** Every change waiting to be sent, in order (results lock their test case, bug changes their bug). */
export function pendingQaOperations(userId, isCurrent) {
  return withLocalData(userId, (local) => local.pendingOperations(), isCurrent)
}

/**
 * The newest result of a case: the last one recorded on this phone (they come after the server's,
 * whatever the phone's clock says), or else the server's newest kept.
 */
async function newestResult(local, testCaseId) {
  const kept = await local.list('test_results', { testCaseId })
  const ops = (await local.pendingOperations({ entity: TEST_RESULT_ENTITY })).filter((op) => op.payload?.testCaseId === testCaseId)
  const all = [...kept, ...localResults(kept, ops)]
  return all.reduce((newest, result) => (!newest || result.executedAt > newest.executedAt ? result : newest), null)
}

/**
 * A result recorded offline (the form's payload, checked by the caller), with the bug report it
 * hands off to when `input.handoff.type` is 'create', all or none. Resolves to
 * { result, bug }: the operations as kept (bug null without one).
 */
export function saveTestResult(userId, testCaseId, input, isCurrent) {
  const resultId = newDraftId()
  const bugId = input.status === 'failed' && input.handoff?.type === 'create' ? newDraftId() : null
  return withLocalData(
    userId,
    async (local) => {
      const testCase = await local.get('test_cases', testCaseId)
      if (!testCase) throw new LocalDatabaseError('not_found', 'This test case isn’t saved on this phone any more.')
      const previous = await newestResult(local, testCaseId)
      const ops = resultOperations({
        testCase, previous, input, userId, resultId, bugId, recordedAt: new Date().toISOString(),
      })
      const changes = []
      if (ops.bug) changes.push({ entity: BUG_ENTITY, entityId: bugId, decide: () => ops.bug })
      changes.push({ entity: TEST_RESULT_ENTITY, entityId: resultId, decide: () => ops.result })
      const kept = await local.changePendingOperations(changes)
      return { bug: ops.bug ? kept[0] : null, result: kept.at(-1) }
    },
    isCurrent,
  )
}
