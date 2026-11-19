/*
 * Offline QA Center (Android app, Step 7): the rules for test results recorded without the server.
 * Pure functions, no storage (the queue is in localRepository.js, its use in platform/offlineQa.js).
 * Built like offline My Tasks and Issues & Bugs (taskChanges.js, bugChanges.js), in the same
 * pending-operations queue:
 *
 * - The server's QA data of a project stays as the server sent it: test cases (test_cases), their
 *   results (test_results) and the project's tasks (tasks). The three lists are whole (not pages),
 *   so each refresh replaces the project's copy; nothing with a change waiting is forgotten.
 * - A result is never changed once recorded (TestResultService only adds them), so a result
 *   recorded offline is a 'create' operation of its own (entity 'test_result', id local-<uuid>),
 *   never merged: two results of the same case are two runs. It keeps what it was recorded after
 *   (the case's newest result then, and the case's updatedAt), for Step 8 to compare.
 * - The time it was recorded on the phone (`recordedAt`) is the device's; the server sets the
 *   real executedAt when the result is sent. It's shown as "saved on this phone", never as the
 *   server's time.
 * - Offline, a result is passed, failed or blocked, with notes (required unless passed) and
 *   evidence links. Not files (they're only kept once the server has them), not sending a bug
 *   back or verifying its fix (the server checks who worked on the fix), not assigning the new bug.
 * - A failure handed off as a new bug becomes a bug report saved on the phone (Issues & Bugs,
 *   Step 6), written with the test's steps like the server's BugReport.java, in the same
 *   transaction; the result links to it by its local id (handoff 'link'). Step 8 sends the bug
 *   first, then the result with the bug's server id. A failure can also name an existing bug.
 *
 * Nothing here talks to the server; sending the queue is Step 8, and the server decides again.
 */
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { TEST_RESULT_STATUSES } from '@/constants/qaMeta.js'
import { BUG_RESULT_MAX, BUG_STEPS_MAX, toBugPayload } from '@/utils/bugValidation.js'
import { RESULT_NOTES_MAX, EVIDENCE_MAX_ITEMS, parseEvidenceLink } from '@/utils/testResultValidation.js'
import { TASK_PRIORITIES } from '@/constants/taskMeta.js'
import { TASK_DESCRIPTION_MAX, TASK_TITLE_MAX, TASK_TITLE_MIN } from '@/utils/taskValidation.js'
import { draftBugOperation } from './bugChanges.js'
import { OPERATIONS, draftKey } from './taskChanges.js'

export const TEST_RESULT_ENTITY = 'test_result'
/** The sync state of each project's QA data (scope_key: the project's id). */
export const QA_SYNC = 'qa'

export const QA_MESSAGES = {
  lockedOnline:
    'This test case has results saved on this phone that haven’t been sent to the server yet, so new results wait until they’re sent. Send them with Sync, in the top bar.',
  bugLockedOnline:
    'This bug has changes saved on this phone that haven’t been sent to the server yet, so it can’t be sent back or verified until they’re sent. Send them with Sync, in the top bar.',
  unreadableOnline:
    'The changes saved on this phone couldn’t be read, so results can’t be recorded right now. Try again, or restart DevFlow.',
  writeOffline: 'Writing and editing test cases needs a connection.',
  filesOffline: 'Reconnect to upload test evidence. Links can be added offline.',
  bugStepsOffline: 'Sending a bug back or verifying its fix needs the server (it checks who worked on the fix).',
  assigneeOffline: 'Assigning the bug needs a connection: it’s saved unassigned on this phone.',
}

/** Severity of a bug handed off from a failed test, from its priority (BugMeta.SEVERITY_FOR_PRIORITY). */
const SEVERITY_FOR_PRIORITY = { critical: 'critical', high: 'major', medium: 'minor', low: 'trivial' }

const truncate = (text, max) => (text.length > max ? text.slice(0, max) : text)
const numbered = (steps, line) => steps.map((step, index) => `${index + 1}. ${line(step)}`).join('\n')

/**
 * A bug report written from a failed test, as the server writes one (BugReport.java): the form's
 * fields (bugValidation.js toBugPayload), unassigned, with no related task (the server's handoff
 * sets none either).
 */
export function bugFromTest(testCase, { title, priority, notes, links = [] }) {
  const steps = testCase.steps ?? []
  const preconditions = (testCase.preconditions ?? '').trim()
  const parts = [`Found by test case ${testCase.key} “${testCase.title}”.`]
  if (preconditions) parts.push(`Preconditions: ${preconditions}`)
  parts.push(`Steps:\n${numbered(steps, (step) => `${step.action}\n   Expected: ${step.expected}`)}`)
  parts.push(`Actual result:\n${notes}`)
  if (links.length) parts.push(`Evidence links:\n${links.map((link) => `- ${link.url}`).join('\n')}`)
  const stepList = numbered(steps, (step) => step.action)
  return toBugPayload({
    title,
    description: truncate(parts.join('\n\n'), TASK_DESCRIPTION_MAX),
    stepsToReproduce: truncate(preconditions ? `Preconditions: ${preconditions}\n${stepList}` : stepList, BUG_STEPS_MAX),
    expectedResult: truncate(numbered(steps, (step) => step.expected), BUG_RESULT_MAX),
    actualResult: truncate(notes, BUG_RESULT_MAX),
    severity: SEVERITY_FOR_PRIORITY[priority] ?? 'minor',
    priority,
    environment: '',
    browserDevice: '',
    assigneeId: '',
    relatedTaskId: '',
  })
}

/**
 * The operations for a result recorded offline: the result's ('create', entity 'test_result'),
 * preceded by its bug report's when the failure is handed off as a new bug.
 *
 * @param {object} args
 * @param {object} args.testCase   the case as kept on the phone
 * @param {object|null} args.previous  the case's newest result when this one was recorded (server's or the phone's)
 * @param {{ status, notes, links, handoff, closeBug }} args.input  the form's payload (qaService.recordTestResult)
 * @param {string} args.resultId   the new result's local id
 * @param {string|null} args.bugId the new bug report's local id, for a handoff 'create'
 * @returns {{ bug: object|null, result: object }}  each { operation, payload, baseVersion }
 */
export function resultOperations({ testCase, previous, input, userId, resultId, bugId = null, recordedAt }) {
  const links = (input.links ?? []).map(({ url, name }) => ({ url, name: name ?? null }))
  let bug = null
  let handoff = null
  if (input.status === 'failed' && input.handoff?.type === 'create') {
    const report = bugFromTest(testCase, { title: input.handoff.title, priority: input.handoff.priority, notes: input.notes, links })
    bug = draftBugOperation({ projectId: testCase.projectId, input: report, reporterId: userId })
    // Where it came from (not sent as a field): the test case and the result, by its local id.
    bug.payload.source = { testCaseId: testCase.id, testResultId: resultId }
    handoff = { type: 'link', taskId: bugId, reopen: false }
  } else if (input.status === 'failed' && input.handoff?.type === 'link') {
    handoff = { type: 'link', taskId: input.handoff.taskId, reopen: false }
  }
  const result = {
    operation: OPERATIONS.CREATE,
    payload: {
      projectId: testCase.projectId,
      testCaseId: testCase.id,
      input: { status: input.status, notes: input.notes, links, handoff, closeBug: false },
      // What it was recorded after, for Step 8 to compare (results have no version).
      base: {
        testCaseUpdatedAt: testCase.updatedAt ?? null,
        previousResultId: previous?.id ?? null,
        previousStatus: previous?.status ?? null,
      },
      recordedById: userId,
      recordedAt,
      // What has to be on the server before this is sent (Step 8): the bug report it links to.
      dependsOn: bug ? [{ entity: 'bug', entityId: bugId }] : [],
    },
    baseVersion: null,
  }
  return { bug, result }
}

/**
 * A result recorded on this phone, as the QA Center shows a result: localRecordedAt is when it was
 * saved on the phone, not a server time. `after` (ISO time): the newest result of its case before
 * it; it is placed just after that, whatever the phone's clock says (as the server places a new
 * result just after the newest one), so the order is the order they were recorded in.
 */
export function localResult(op, after = null) {
  const { projectId, testCaseId, input, base, recordedById, recordedAt } = op.payload
  return {
    id: op.entityId,
    testCaseId,
    projectId,
    status: input.status,
    notes: input.notes,
    evidence: input.links.map((link, index) => ({ id: `${op.entityId}-${index}`, type: 'link', name: link.name ?? link.url, url: link.url })),
    bugTaskId: input.handoff?.taskId ?? null,
    retestOfResultId: base.previousStatus === 'failed' ? base.previousResultId : null,
    executedById: recordedById,
    executedAt: placedAfter(recordedAt ?? op.createdAt, after),
    localRecordedAt: recordedAt ?? op.createdAt,
    localDraft: true,
    pendingSync: true,
  }
}

/** `time`, or a millisecond after `after` when that is the same or later. */
function placedAfter(time, after) {
  if (!after || time > after) return time
  return new Date(new Date(after).getTime() + 1).toISOString()
}

/**
 * The results recorded on this phone (in queue order) as the QA Center shows them, each after the
 * newest result of its case before it: the server's kept, then the phone's earlier ones.
 */
export function localResults(results, operations) {
  const newest = {}
  for (const result of results) {
    if (!newest[result.testCaseId] || result.executedAt > newest[result.testCaseId]) newest[result.testCaseId] = result.executedAt
  }
  return operations
    .filter((op) => op.entity === TEST_RESULT_ENTITY && op.operation === OPERATIONS.CREATE)
    .map((op) => {
      const shown = localResult(op, newest[op.payload.testCaseId])
      newest[op.payload.testCaseId] = shown.executedAt
      return shown
    })
}

/** A bug reported on this phone as the QA Center lists a task (a bug handed off, its link). */
export function draftBugTask(op) {
  const { projectId, input } = op.payload
  return {
    id: op.entityId,
    key: draftKey(op.entityId),
    projectId,
    title: input.title,
    type: 'bug',
    status: 'todo',
    priority: input.priority,
    assigneeId: null,
    localDraft: true,
    pendingSync: true,
  }
}

/**
 * A project's QA data with what was saved on this phone on top: its results recorded offline, and
 * the bug reports saved on the phone among its tasks (so a result's bug shows).
 */
export function withPendingQa({ testCases, results, tasks }, operations, projectId) {
  const mine = operations.filter((op) => op.operation === OPERATIONS.CREATE && op.payload?.projectId === projectId)
  return {
    testCases,
    results: [...results, ...localResults(results, mine)],
    tasks: [...tasks, ...mine.filter((op) => op.entity === 'bug').map(draftBugTask)],
  }
}

/**
 * Without what Issues & Bugs shows (for someone who can no longer see the project's bugs, as the
 * server does for them): no bug tasks, and no result's bug.
 */
export function withoutBugs({ testCases, results, tasks }) {
  return {
    testCases,
    results: results.map((result) => (result.bugTaskId ? { ...result, bugTaskId: null } : result)),
    tasks: tasks.filter((task) => task.type !== 'bug'),
  }
}

/** The test cases with results waiting to be sent (their ids). */
export function casesWithPendingResults(operations) {
  return new Set(operations.filter((op) => op.entity === TEST_RESULT_ENTITY).map((op) => op.payload?.testCaseId))
}

/**
 * Offline, why this person can't record results in the project ('' if they can): work access
 * there, and qa.execute, as the server last said (TestResultService: RUN_QA).
 *
 * @param {{ canWork: boolean, readOnlyReason?: string, has: (permission: string) => boolean }} actor
 */
export function offlineRunDenial(actor) {
  if (!actor.canWork) return actor.readOnlyReason || 'You can only view this project.'
  if (!actor.has(PROJECT_PERMISSIONS.RUN_QA)) {
    return 'Your project role doesn’t include running tests: QA Engineers or leads run them.'
  }
  return ''
}

/**
 * What the form sends, checked again for the phone (whatever called it): { field: message }.
 * The server's rules (TestResultService), and the offline ones: no files, no bug sent back or
 * verified, a new bug only with bugs.create, unassigned; a linked bug one of the project's.
 */
export function offlineResultProblems(input, { actor, bugTaskIds = [] }) {
  const errors = {}
  const notes = (input.notes ?? '').trim()
  if (!TEST_RESULT_STATUSES.some((item) => item.key === input.status)) errors.status = 'Choose a result.'
  if (input.status === 'failed' && !notes) errors.notes = 'Describe what happened instead of the expected result.'
  else if (input.status === 'blocked' && !notes) errors.notes = 'Describe what is blocking this test.'
  else if (notes.length > RESULT_NOTES_MAX) errors.notes = `Keep this under ${RESULT_NOTES_MAX} characters (now ${notes.length}).`
  if (input.files?.length) errors.evidence = QA_MESSAGES.filesOffline
  const links = input.links ?? []
  if (links.length > EVIDENCE_MAX_ITEMS) errors.evidence = `A result can have up to ${EVIDENCE_MAX_ITEMS} evidence items.`
  if (links.some((link) => parseEvidenceLink(link.url ?? '').error)) errors.evidence = 'Enter full links, starting with https://'
  if (input.closeBug) errors.closeBug = QA_MESSAGES.bugStepsOffline
  const handoff = input.status === 'failed' ? input.handoff : null
  if (handoff && !['create', 'link'].includes(handoff.type)) errors.handoff = 'Choose how to hand the failure to developers.'
  if (handoff?.type === 'create') {
    if (!actor.has(PROJECT_PERMISSIONS.CREATE_BUGS)) errors.handoff = 'Reporting bugs is turned off for you in this project.'
    if (handoff.assigneeId) errors.bugAssigneeId = QA_MESSAGES.assigneeOffline
    const title = (handoff.title ?? '').trim()
    if (!title) errors.bugTitle = 'Enter a title for the bug.'
    else if (title.length < TASK_TITLE_MIN) errors.bugTitle = `Use at least ${TASK_TITLE_MIN} characters.`
    else if (title.length > TASK_TITLE_MAX) errors.bugTitle = `Keep the title under ${TASK_TITLE_MAX} characters (now ${title.length}).`
    if (!TASK_PRIORITIES.some((item) => item.key === handoff.priority)) errors.bugPriority = 'Choose a priority.'
  } else if (handoff?.type === 'link') {
    if (!actor.has(PROJECT_PERMISSIONS.VIEW_BUGS)) errors.handoff = 'You can’t see this project’s bugs.'
    if (!bugTaskIds.includes(handoff.taskId)) errors.bugTaskId = 'Choose a bug in this project.'
    if (handoff.reopen) errors.handoff = QA_MESSAGES.bugStepsOffline
  }
  return errors
}
