/*
 * Issues & Bugs with the Android app's local data (Step 6), for IssuesView and BugDetailView.
 *
 * - In a browser: listPage and loadBug are the API calls, and nothing else does anything.
 * - In the app, online: the server's bugs, kept on the phone as they arrive (the list's pages, and
 *   each bug opened), with any change still waiting to be sent shown on top. Now and then (at most
 *   every few minutes per list) the whole list of the projects shown is kept too, every page of it,
 *   and the full bugs assigned to or reported by the person, so they can be opened offline. A bug
 *   with unsent changes can't be changed online until they're sent (Step 8).
 * - In the app, offline: the bugs kept on the phone, searched, filtered, sorted and paged here as
 *   the API would, with the changes made offline on top. Bug reports, edits and some workflow
 *   steps are saved on the phone only (offline/bugChanges.js has the rules); nothing is sent.
 *
 * What is offered offline follows the permissions the server last sent (the offline snapshot);
 * they are provisional, and the server checks every change again when it is sent.
 */
import { computed, ref, shallowRef } from 'vue'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import {
  BUG_MESSAGES,
  detailsOutdated,
  draftBug,
  hasDetails,
  localBugPage,
  offlineEditDenial,
  offlineStepDenial,
  offlineSteps,
  withBugChanges,
  withPendingBugs,
} from '@/offline/bugChanges.js'
import { OPERATIONS } from '@/offline/taskChanges.js'
import { isNativeApp } from '@/platform/platform.js'
import { fetchBug, fetchBugs } from '@/services/bugService.js'
import { fetchProjectTasks } from '@/services/taskService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { ALL_PROJECTS, toBugParams } from '@/utils/bugList.js'
import { changedBugFields, toBugPayload, validateBugForm, validateTransitionNote } from '@/utils/bugValidation.js'
import { ERROR_MESSAGES, localSaveMessage, logDiagnostic } from '@/utils/errorMessages.js'
import { useSyncStore } from '@/stores/syncStore.js'
import { restrictionsOf } from '@/utils/permissions.js'

// Loaded once, the first time it's needed (a failed load is tried again next time).
let nativeModule = null
function loadNative() {
  nativeModule ??= import('@/platform/offlineBugs.js').catch((error) => {
    nativeModule = null
    throw error
  })
  return nativeModule
}

/** How often a list is kept whole (every page), at most. */
const KEEP_LIST_EVERY_MS = 5 * 60 * 1000
const KEEP_PAGE_SIZE = 50 // the API's largest page
const KEEP_MAX_PAGES = 40 // 2,000 bugs: a longer list is kept as far as it goes, and nothing is forgotten
/** Full bugs fetched per keeping, at most (assigned to or reported by the person, not closed). */
const KEEP_DETAILS_MAX = 20

/** How a bug report saved on the phone is called until the server gives it a key. */
export const DRAFT_KEY = /^DRAFT-[0-9A-F]{8}$/i

// Shared by both pages: the signed-in person's (userId) bug changes waiting to be sent, as last
// read. `unreadable`: the last read failed, so it isn't known which bugs have changes.
const shared = { userId: null, operations: shallowRef([]), unreadable: ref(false) }
// When each list (a project's id, or 'all', per user) was last kept whole, or is being kept.
const keeping = new Map()

/** An error to show: what went wrong on the phone, and that nothing was saved. */
function notSaved(error) {
  if (error?.code === 'signed_out') return error
  if (error?.code === 'invalid_step') return new Error(error.message, { cause: error })
  logDiagnostic('Saving on this phone', error)
  return new Error(localSaveMessage(error), { cause: error })
}

/** Like the API's 404, for a bug that isn't on the phone (the page shows "Bug not found"). */
function notOnPhone(message) {
  return Object.assign(new Error(message), { status: 404, offline: true })
}

/** Like the API's validation error: the form shows each message on its field. */
function invalid(errors) {
  return Object.assign(new Error('Some fields need fixing before this can be saved.'), { errors })
}

export function useLocalBugs() {
  const auth = useAuthStore()
  const workspace = useWorkspaceStore()
  const enabled = isNativeApp()

  // Someone else signed in without the app restarting (the server had ended the last sign-in):
  // the queue last read isn't theirs.
  if (shared.userId !== (auth.user?.id ?? null)) {
    shared.userId = auth.user?.id ?? null
    shared.operations.value = []
    shared.unreadable.value = false
  }

  const offline = computed(() => enabled && auth.isOffline)
  /** When each project's whole list was last kept on the phone ({ projectId: ISO time }), offline. */
  const syncedAt = ref({})
  const operations = shared.operations
  const updates = computed(
    () => new Map(operations.value.filter((op) => op.operation === OPERATIONS.UPDATE).map((op) => [op.entityId, op])),
  )
  const pendingIds = computed(() => new Set(operations.value.map((op) => op.entityId)))
  const pendingCount = computed(() => operations.value.length)

  const userId = () => auth.user?.id
  const signedInAs = (id) => () => auth.user?.id === id
  /** The projects whose Issues & Bugs the person sees (offline: as of the snapshot). */
  const bugProjectIds = () =>
    workspace.projects.filter((project) => auth.canOpenModuleIn('issues', project)).map((project) => project.id)
  const scopeIds = (scopeId) => (scopeId === ALL_PROJECTS ? bugProjectIds() : bugProjectIds().filter((id) => id === scopeId))

  /** The person as the offline rules see them in the bug's project. */
  function actor(projectId) {
    const project = workspace.projectsById[projectId]
    return {
      userId: userId(),
      canWork: auth.canWorkIn(project),
      readOnlyReason: auth.whyReadOnly(),
      has: (permission) => auth.canIn(project, permission),
      restricted: (permission) => restrictionsOf(project, userId()).includes(permission),
    }
  }

  /** Reads the phone's queue again (online). A failure leaves every bug locked (fail closed). */
  async function refreshPending() {
    const id = userId()
    if (!enabled || !id) return
    try {
      operations.value = await (await loadNative()).pendingBugOperations(id, signedInAs(id))
      shared.unreadable.value = false
    } catch (error) {
      shared.unreadable.value = true
      console.warn('Bug changes saved on this phone couldn’t be read:', error?.code ?? '', error?.message ?? error)
    }
  }

  /** A bug from the server with its pending change on top. */
  function overlay(bug) {
    const op = updates.value.get(bug.id)
    return op ? withBugChanges(bug, op) : bug
  }

  /** Whether the queue, as last read, has a change of this bug (or id). */
  const hasPending = (bugOrId) => pendingIds.value.has(typeof bugOrId === 'string' ? bugOrId : bugOrId?.id)

  /** The drafts (bugs reported on this phone) of the projects in `scopeId` (a project's id or 'all'). */
  function draftsIn(scopeId) {
    const ids = new Set(scopeIds(scopeId))
    return operations.value
      .filter((op) => op.operation === OPERATIONS.CREATE)
      .map(draftBug)
      .filter((bug) => ids.has(bug.projectId))
  }

  // ---------- Keeping bugs on the phone (online) ----------

  function warnNotKept(what, error) {
    console.warn(`Issues & Bugs: ${what} not kept on this phone:`, error?.code ?? '', error?.message ?? error)
  }

  /**
   * Only the bugs of projects whose Issues & Bugs the person sees now: what the server sent a
   * moment ago may be of a project they were just taken off (its bugs were removed from the phone).
   */
  function stillVisible(bugs) {
    const ids = new Set(bugProjectIds())
    return bugs.filter((bug) => ids.has(bug.projectId))
  }

  /**
   * Every page of the list (oldest first: bugs are never deleted, so the list only grows at its
   * end), kept on the phone. Throws when the list couldn't be read or kept.
   */
  async function keepWholeList(id, scopeId) {
    const projectIds = scopeIds(scopeId)
    if (!projectIds.length) return []
    const since = new Date().toISOString() // bugs kept on the phone from now on aren't forgotten
    const bugs = []
    let total = null
    let complete = false
    for (let page = 0; page < KEEP_MAX_PAGES; page += 1) {
      if (!signedInAs(id)() || auth.isOffline) return []
      const result = await fetchBugs({ projectId: scopeId, sort: 'oldest', page, size: KEEP_PAGE_SIZE })
      // The list changed while it was read (a bug added): kept, but nothing forgotten.
      if (total !== null && result.totalItems !== total) break
      total = result.totalItems
      bugs.push(...result.items)
      if (page >= result.totalPages - 1) {
        complete = bugs.length === total
        break
      }
    }
    const visible = stillVisible(bugs)
    const still = new Set(bugProjectIds())
    const completeFor = complete ? projectIds.filter((projectId) => still.has(projectId)) : null
    await (await loadNative()).cacheBugList(id, visible, { completeFor, since }, signedInAs(id))
    return visible
  }

  /**
   * The person's own bugs of the list (assigned to or reported by them, not closed), kept whole
   * so they open and can be edited offline. One that fails is tried again the next time.
   */
  async function keepOwnBugs(id, bugs) {
    const native = await loadNative()
    const kept = new Map((await native.readBugs(id, [], signedInAs(id))).bugs.map((bug) => [bug.id, bug]))
    const wanted = bugs
      .filter((bug) => (bug.assigneeId === id || bug.reporterId === id) && bug.status !== 'closed')
      .filter((bug) => kept.get(bug.id)?.detailUpdatedAt !== bug.updatedAt)
      .slice(0, KEEP_DETAILS_MAX)
    for (const bug of wanted) {
      if (!signedInAs(id)() || auth.isOffline) return
      try {
        const [whole] = stillVisible([await fetchBug(bug.key)])
        if (whole) await native.cacheBug(id, whole, signedInAs(id))
      } catch (error) {
        warnNotKept(bug.key, error)
      }
    }
  }

  /** Online: keeps the whole list of `scopeId` in the background, at most every few minutes. */
  function keepListSoon(scopeId) {
    const id = userId()
    if (!enabled || !id || auth.isOffline) return
    const key = `${id}:${scopeId}`
    const last = keeping.get(key)
    if (last && (last.running || Date.now() - last.at < KEEP_LIST_EVERY_MS)) return
    const entry = { at: Date.now(), running: true }
    keeping.set(key, entry)
    keepWholeList(id, scopeId)
      .then(
        (bugs) => keepOwnBugs(id, bugs).catch((error) => warnNotKept('your bugs’ details', error)),
        (error) => {
          warnNotKept('the bug list', error)
          entry.at = 0 // the list itself wasn't kept: try again next time
        },
      )
      .finally(() => {
        entry.running = false
      })
  }

  // ---------- Reading ----------

  /**
   * One page of the list for the list state (utils/bugList.js) and scope (a project's id or 'all'),
   * in the API's shape. Offline: from the phone. Online: from the server, kept on the phone, with
   * the pending changes on top.
   */
  async function listPage(state, scopeId) {
    const params = toBugParams(state, scopeId)
    if (!enabled) return fetchBugs(params)
    const id = userId()
    if (auth.isOffline) {
      const ids = scopeIds(scopeId)
      let saved
      try {
        saved = await (await loadNative()).readBugs(id, ids, signedInAs(id))
      } catch (error) {
        logDiagnostic('Reading this phone’s saved data', error)
        throw new Error(ERROR_MESSAGES.localLoadFailed, { cause: error })
      }
      operations.value = saved.operations
      shared.unreadable.value = false
      syncedAt.value = saved.syncedAt
      return localBugPage(withPendingBugs(saved.bugs, saved.operations), state, ids)
    }
    const page = await fetchBugs(params)
    loadNative()
      .then((native) => native.cacheBugList(id, stillVisible(page.items), {}, signedInAs(id)))
      .catch((error) => warnNotKept('this page of bugs', error))
    keepListSoon(scopeId)
    await refreshPending()
    return { ...page, items: page.items.map(overlay) }
  }

  /** The related task of a draft, from the tasks on the phone ({ id, key, title, type, status }), or null. */
  async function relatedTaskOf(bug) {
    if (!bug.relatedTaskId) return null
    try {
      const tasks = await (await loadNative()).readRelatedTasks(userId(), bug.projectId, signedInAs(userId()))
      return tasks.find((task) => task.id === bug.relatedTaskId) ?? null
    } catch {
      return null
    }
  }

  /**
   * The bug with this key from the phone, as its page shows it, or null if it isn't there (or is
   * of a project whose bugs the person no longer sees). `reportsOnly`: only a report saved on it.
   */
  async function bugOnPhone(id, key, { reportsOnly = false } = {}) {
    let saved
    try {
      saved = await (await loadNative()).readBug(id, key, signedInAs(id))
    } catch (error) {
      logDiagnostic('Reading this phone’s saved data', error)
      throw new Error(ERROR_MESSAGES.localLoadFailed, { cause: error })
    }
    const { bug, operation } = saved
    const visible = bugProjectIds()
    if (operation?.operation === OPERATIONS.CREATE) {
      if (!visible.includes(operation.payload.projectId)) return null
      rememberOperation(operation.entityId, operation)
      const draft = draftBug(operation)
      return { ...draft, relatedTask: await relatedTaskOf(draft) }
    }
    if (reportsOnly || !bug || !visible.includes(bug.projectId)) return null
    rememberOperation(bug.id, operation)
    return operation ? withBugChanges(bug, operation) : bug
  }

  /**
   * One bug by key, as its page shows it. Offline, it comes from the phone, and so does a report
   * saved on it (DRAFT-1A2B3C4D) online; any other bug comes from the server and is kept on the phone.
   */
  async function loadBug(key) {
    if (!enabled) return fetchBug(key)
    const id = userId()
    if (auth.isOffline) {
      const kept = await bugOnPhone(id, key)
      if (kept) return kept
      throw notOnPhone(`${key} isn’t saved on this phone. Bugs are kept when their list or page is opened online.`)
    }
    if (DRAFT_KEY.test(key)) {
      // Not a report on this phone: the server may have a bug with such a key (a project called DRAFT).
      const report = await bugOnPhone(id, key, { reportsOnly: true })
      if (report) return report
    }
    const bug = await fetchBug(key)
    if (stillVisible([bug]).length) {
      loadNative()
        .then((native) => native.cacheBug(id, bug, signedInAs(id)))
        .catch((error) => warnNotKept(bug.key, error))
    }
    await refreshPending()
    return overlay(bug)
  }

  /** The tasks a bug report can name as related: online the project's, offline those on the phone. */
  async function relatedTasks(projectId) {
    if (!offline.value) return fetchProjectTasks(projectId)
    return (await loadNative()).readRelatedTasks(userId(), projectId, signedInAs(userId()))
  }

  // ---------- What can be changed ----------

  /** Why this bug can't be edited here and now because of local data or offline rules ('' if it can). */
  function editDenial(bug) {
    if (!enabled || !bug) return ''
    if (offline.value) return offlineEditDenial(bug, actor(bug.projectId))
    if (bug.localDraft) return BUG_MESSAGES.lockedOnline
    if (shared.unreadable.value) return BUG_MESSAGES.unreadableOnline
    return hasPending(bug) ? BUG_MESSAGES.lockedOnline : ''
  }

  /** Offline: the workflow steps this person can take on the bug as shown. */
  const steps = (bug) => (bug ? offlineSteps(bug, actor(bug.projectId)) : [])

  /** Online, before changing a bug on the server: refuses (throws) if it has unsent changes. */
  async function assertEditable(bug) {
    if (!enabled || offline.value) return
    await refreshPending()
    const denial = editDenial(bug)
    if (denial) throw new Error(denial)
  }

  function rememberOperation(entityId, op) {
    const others = operations.value.filter((existing) => existing.entityId !== entityId)
    operations.value = op ? [...others, op] : others
    useSyncStore().refresh() // the top bar's count and each record's badge come from the queue (Step 9)
  }

  // ---------- Saving offline ----------

  /** Offline: a bug report saved on the phone (a draft). Resolves to the draft as its page shows it. */
  async function reportBug(projectId, values) {
    const id = userId()
    const who = actor(projectId)
    if (!bugProjectIds().includes(projectId) || !who.canWork || !who.has(PROJECT_PERMISSIONS.CREATE_BUGS)) {
      throw new Error('You can’t report bugs in this project.')
    }
    const input = toBugPayload(values)
    if (input.assigneeId) throw new Error(BUG_MESSAGES.assigneeOffline)
    // The form's rules again (whatever called this): the server would refuse the report later.
    const errors = validateBugForm(values)
    if (Object.keys(errors).length) throw invalid(errors)
    if (input.relatedTaskId && !(await relatedTasks(projectId)).some((task) => task.id === input.relatedTaskId)) {
      throw new Error('Choose a task saved on this phone, or none.')
    }
    let op
    try {
      op = await (await loadNative()).saveBugDraft(id, { projectId, input }, signedInAs(id))
    } catch (error) {
      throw notSaved(error)
    }
    rememberOperation(op.entityId, op)
    return draftBug(op)
  }

  /**
   * Offline: the bug form's values saved as a change on the phone. Resolves to the bug as its page
   * shows it now, or null when nothing changed; `revertedLocally` when it matches the server again.
   */
  async function editBug(bug, values) {
    const denial = offlineEditDenial(bug, actor(bug.projectId))
    if (denial) throw new Error(denial)
    const changes = changedBugFields(bug, values)
    if ('assigneeId' in changes) throw new Error(BUG_MESSAGES.assigneeOffline)
    const errors = validateBugForm(values, {
      before: bug.localDraft ? null : bug,
      allowedAssigneeIds: [values.assigneeId].filter(Boolean),
    })
    if (Object.keys(errors).length) throw invalid(errors)
    if ('relatedTaskId' in changes) {
      if (!bug.localDraft) throw new Error('Changing the related task needs a connection: the server checks the task.')
      if (changes.relatedTaskId && !(await relatedTasks(bug.projectId)).some((task) => task.id === changes.relatedTaskId)) {
        throw new Error('Choose a task saved on this phone, or none.')
      }
    }
    if (!Object.keys(changes).length) return null
    const id = userId()
    let saved
    try {
      saved = await (await loadNative()).saveBugChange(id, bug.id, changes, signedInAs(id))
    } catch (error) {
      throw notSaved(error)
    }
    const { operation, server } = saved
    rememberOperation(bug.id, operation)
    if (!operation) return { ...server, revertedLocally: true }
    if (operation.operation === OPERATIONS.CREATE) {
      const draft = draftBug(operation)
      return { ...draft, relatedTask: await relatedTaskOf(draft) }
    }
    return withBugChanges(server, operation)
  }

  /** Offline: a workflow step saved on the phone. Resolves to the bug as its page shows it now. */
  async function takeStep(bug, action, note) {
    const denial = offlineStepDenial(action, bug, actor(bug.projectId))
    if (denial) throw new Error(denial)
    const noteProblem = validateTransitionNote(action, note ?? '')
    if (noteProblem) throw invalid({ note: noteProblem })
    const id = userId()
    let saved
    try {
      saved = await (await loadNative()).saveBugStep(id, bug.id, { action, note: (note ?? '').trim() }, signedInAs(id))
    } catch (error) {
      throw notSaved(error)
    }
    rememberOperation(bug.id, saved.operation)
    return withBugChanges(saved.server, saved.operation)
  }

  return {
    enabled,
    offline,
    syncedAt,
    pendingCount,
    listPage,
    loadBug,
    relatedTasks,
    draftsIn,
    overlay,
    hasPending,
    editDenial,
    steps,
    assertEditable,
    reportBug,
    editBug,
    takeStep,
    hasDetails,
    detailsOutdated,
  }
}
