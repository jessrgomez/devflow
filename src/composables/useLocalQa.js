/*
 * The QA Center with the Android app's local data (Step 7): pass it to useProjectQa as `local`.
 *
 *   const local = useLocalQa()
 *   const qa = useProjectQa(() => project.value?.id, { local })
 *
 * - In a browser: loadProjectQa is fetchProjectQa, and nothing else does anything.
 * - In the app, online: the server's QA data of the project, kept on the phone each time it loads,
 *   with the results recorded offline on top. A test case with results waiting to be sent takes
 *   no new result online until they're sent (Step 8), and a bug with changes waiting isn't sent
 *   back or verified from here: before each online result the phone's queue is read again, and
 *   when it can't be read, nothing is recorded.
 * - In the app, offline: the data as last kept, with what was recorded offline on top. A result
 *   (and the bug report it hands off to) is saved on the phone only (offline/qaChanges.js has the
 *   rules); nothing is sent to the server.
 *
 * What is offered offline follows the permissions the server last sent (the offline snapshot);
 * they are provisional, and the server checks every change again when it is sent.
 */
import { computed, ref, shallowRef } from 'vue'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import {
  QA_MESSAGES,
  TEST_RESULT_ENTITY,
  casesWithPendingResults,
  draftBugTask,
  localResult,
  offlineResultProblems,
  offlineRunDenial,
  withPendingQa,
  withoutBugs,
} from '@/offline/qaChanges.js'
import { isNativeApp } from '@/platform/platform.js'
import { fetchProjectQa } from '@/services/qaService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { ERROR_MESSAGES, localSaveMessage, logDiagnostic } from '@/utils/errorMessages.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { useSyncStore } from '@/stores/syncStore.js'

// Loaded once, the first time it's needed (a failed load is tried again next time).
let nativeModule = null
function loadNative() {
  nativeModule ??= import('@/platform/offlineQa.js').catch((error) => {
    nativeModule = null
    throw error
  })
  return nativeModule
}

// The signed-in person's (userId) changes waiting to be sent, as last read; `unreadable`: that
// read failed, so it isn't known which test cases and bugs have changes.
const shared = { userId: null, operations: shallowRef([]), unreadable: ref(false) }

/** Like the API's validation error: the form shows each message on its field. */
function invalid(errors) {
  return Object.assign(new Error(Object.values(errors)[0] ?? 'Some fields need fixing.'), { errors })
}

/** An error to show: what went wrong on the phone, and that nothing was saved. */
function notSaved(error) {
  if (error?.code === 'signed_out') return error
  logDiagnostic('Saving on this phone', error)
  return new Error(localSaveMessage(error), { cause: error })
}

export function useLocalQa() {
  const auth = useAuthStore()
  const workspace = useWorkspaceStore()
  const enabled = isNativeApp()

  // Someone else signed in without the app restarting: the queue last read isn't theirs.
  if (shared.userId !== (auth.user?.id ?? null)) {
    shared.userId = auth.user?.id ?? null
    shared.operations.value = []
    shared.unreadable.value = false
  }

  const offline = computed(() => enabled && auth.isOffline)
  /** When each project's QA data was last kept on the phone ({ projectId: ISO time }). */
  const keptAt = ref({})
  /** When the project's QA data was last kept on the phone (ISO time), or null. */
  const cachedAt = (projectId) => keptAt.value[projectId] ?? null
  const noteKept = (projectId, time) => {
    keptAt.value = { ...keptAt.value, [projectId]: time }
  }
  const operations = shared.operations
  const pendingCases = computed(() => casesWithPendingResults(operations.value))
  const pendingIds = computed(() => new Set(operations.value.map((op) => op.entityId)))

  const userId = () => auth.user?.id
  const signedInAs = (id) => () => auth.user?.id === id
  const seesQa = (projectId) => auth.canOpenModuleIn('qa', workspace.projectsById[projectId])

  /** Results recorded on this phone not sent yet, in the project. */
  function pendingCount(projectId) {
    return operations.value.filter((op) => op.entity === TEST_RESULT_ENTITY && op.payload?.projectId === projectId).length
  }

  /** The person as the offline rules see them in the project. */
  function actor(projectId) {
    const project = workspace.projectsById[projectId]
    return {
      canWork: auth.canWorkIn(project),
      readOnlyReason: auth.whyReadOnly(),
      has: (permission) => auth.canIn(project, permission),
    }
  }

  /** Reads the phone's queue again (online). A failure leaves recording locked (fail closed). */
  async function refreshPending() {
    const id = userId()
    if (!enabled || !id) return
    try {
      operations.value = await (await loadNative()).pendingQaOperations(id, signedInAs(id))
      shared.unreadable.value = false
    } catch (error) {
      shared.unreadable.value = true
      console.warn('Changes saved on this phone couldn’t be read:', error?.code ?? '', error?.message ?? error)
    }
  }

  /**
   * One project's QA data ({ testCases, results, tasks }), with what was saved on the phone on
   * top. Offline: from the phone. Online: from the server, and kept on the phone.
   */
  async function loadProjectQa(projectId) {
    if (!enabled) return fetchProjectQa(projectId)
    const id = userId()
    if (auth.isOffline) {
      let saved
      try {
        saved = await (await loadNative()).readProjectQa(id, projectId, signedInAs(id))
      } catch (error) {
        logDiagnostic('Reading this phone’s saved data', error)
        throw new Error(ERROR_MESSAGES.localLoadFailed, { cause: error })
      }
      operations.value = saved.operations
      shared.unreadable.value = false
      noteKept(projectId, saved.cachedAt)
      const shown = withPendingQa(saved, saved.operations, projectId)
      // Issues & Bugs turned off for the person here since: its bugs aren't shown (as online).
      return auth.canIn(projectId, PROJECT_PERMISSIONS.VIEW_BUGS) ? shown : withoutBugs(shown)
    }
    const since = new Date().toISOString()
    const data = await fetchProjectQa(projectId)
    // The queue first (the page waits for it), then the copy is kept in the background; not if QA
    // was just turned off for the person here (the next online check removes its data).
    await refreshPending()
    if (seesQa(projectId)) {
      loadNative()
        .then((native) => native.cacheProjectQa(id, projectId, data, { since }, signedInAs(id)))
        .then((time) => noteKept(projectId, time))
        .catch((error) => console.warn('QA Center: not kept on this phone:', error?.code ?? '', error?.message ?? error))
    }
    return withPendingQa(data, operations.value, projectId)
  }

  // ---------- What can be done ----------

  /** Offline, why this person can't record results in the project ('' if they can, or online). */
  function runDenial(projectId) {
    if (!offline.value || !projectId) return ''
    return offlineRunDenial(actor(projectId))
  }

  /** Online, why this test case takes no new result now because of the phone's queue ('' if it can). */
  function caseDenial(testCaseId) {
    if (!enabled || offline.value) return ''
    if (shared.unreadable.value) return QA_MESSAGES.unreadableOnline
    return pendingCases.value.has(testCaseId) ? QA_MESSAGES.lockedOnline : ''
  }

  /**
   * Online, before recording a result on the server: refuses (throws) if the case has results
   * waiting, or the result would send back or verify a bug (`bugId`) that has changes waiting.
   */
  async function assertCanRecord(testCaseId, input, bugId) {
    if (!enabled || offline.value) return
    await refreshPending()
    const denial = caseDenial(testCaseId)
    if (denial) throw new Error(denial)
    const movesBug = (input.status === 'failed' && input.handoff?.type === 'link' && input.handoff.reopen) || input.closeBug
    const target = input.handoff?.type === 'link' ? input.handoff.taskId : bugId
    if (movesBug && target && pendingIds.value.has(target)) throw new Error(QA_MESSAGES.bugLockedOnline)
  }

  // ---------- Saving offline ----------

  /**
   * Offline: a result saved on the phone, and the bug report it hands off to. Resolves like the
   * server's answer, { result, bugTask }, as the QA Center shows them (bugTask: the report, or null).
   *
   * @param {object} testCase  the case (a row of the QA Center)
   * @param {object} input     the form's payload (qaService.recordTestResult)
   * @param {{ bugTaskIds: string[] }} context  the project's bugs a failure can name
   */
  async function recordResult(testCase, input, { bugTaskIds = [] } = {}) {
    const who = actor(testCase.projectId)
    const denial = offlineRunDenial(who)
    if (denial) throw new Error(denial)
    if (!seesQa(testCase.projectId)) throw new Error('You can’t see this project’s QA Center.')
    const problems = offlineResultProblems(input, { actor: who, bugTaskIds })
    if (Object.keys(problems).length) throw invalid(problems)
    const id = userId()
    let saved
    try {
      saved = await (await loadNative()).saveTestResult(
        id,
        testCase.id,
        { ...input, notes: (input.notes ?? '').trim(), files: [] },
        signedInAs(id),
      )
    } catch (error) {
      throw notSaved(error)
    }
    operations.value = [...operations.value, ...[saved.bug, saved.result].filter(Boolean)]
    useSyncStore().refresh() // the top bar's count and each record's badge come from the queue (Step 9)
    return { result: localResult(saved.result), bugTask: saved.bug ? draftBugTask(saved.bug) : null }
  }

  return {
    offline,
    cachedAt,
    pendingCount,
    loadProjectQa,
    runDenial,
    caseDenial,
    assertCanRecord,
    recordResult,
  }
}
