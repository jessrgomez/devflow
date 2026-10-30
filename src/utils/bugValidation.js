/*
 * Rules for the bug form and the workflow notes. Pure functions, with the same
 * limits and messages as BugValidator.java and BugWorkflow.java (the API checks again).
 * Returns { fieldName: message }; an empty object means valid.
 */
import { BUG_ENVIRONMENTS, BUG_SEVERITIES, getBugActionMeta } from '@/constants/bugMeta.js'
import { TASK_PRIORITIES } from '@/constants/taskMeta.js'
import { TASK_DESCRIPTION_MAX, TASK_TITLE_MAX, TASK_TITLE_MIN } from './taskValidation.js'

export const BUG_STEPS_MAX = 4000
export const BUG_RESULT_MAX = 1000
export const BUG_BROWSER_MAX = 120
export const BUG_NOTE_MAX = 1000
export const BUG_ATTACHMENTS_MAX = 20

const isOneOf = (list, key) => list.some((item) => item.key === key)

/** The form's values for a bug from the API (or empty values for a new one). */
export function bugFormValues(bug = null) {
  return {
    title: bug?.title ?? '',
    description: bug?.description ?? '',
    stepsToReproduce: bug?.stepsToReproduce ?? '',
    expectedResult: bug?.expectedResult ?? '',
    actualResult: bug?.actualResult ?? '',
    severity: bug?.severity ?? '',
    priority: bug?.priority ?? 'medium',
    environment: bug?.environment ?? '',
    browserDevice: bug?.browserDevice ?? '',
    assigneeId: bug?.assigneeId ?? '',
    relatedTaskId: bug?.relatedTask?.id ?? '',
  }
}

/**
 * @param {Object} values  Raw form values (strings from inputs).
 * @param {Object} context
 * @param {Object|null} context.before   The bug being edited, or null for a new bug. Bugs from before bug
 *                                       tracking may have no steps or results: those can stay empty, but
 *                                       text that is there can't be removed.
 * @param {string[]} context.allowedAssigneeIds
 */
export function validateBugForm(values, { before = null, allowedAssigneeIds = [] } = {}) {
  const errors = {}
  const title = values.title.trim()

  if (!title) errors.title = 'Enter a title.'
  else if (title.length < TASK_TITLE_MIN) errors.title = `Use at least ${TASK_TITLE_MIN} characters.`
  else if (title.length > TASK_TITLE_MAX) {
    errors.title = `Keep the title under ${TASK_TITLE_MAX} characters (now ${title.length}).`
  }

  const description = values.description.trim()
  if (description.length > TASK_DESCRIPTION_MAX) {
    errors.description = `Keep the description under ${TASK_DESCRIPTION_MAX} characters (now ${description.length}).`
  }

  const textFields = [
    ['stepsToReproduce', BUG_STEPS_MAX, 'List the steps that make the bug happen.'],
    ['expectedResult', BUG_RESULT_MAX, 'Describe what should happen.'],
    ['actualResult', BUG_RESULT_MAX, 'Describe what happens instead.'],
  ]
  for (const [field, max, missing] of textFields) {
    const text = values[field].trim()
    const wasEmpty = before !== null && !(before[field] ?? '').trim()
    if (!text && !wasEmpty) errors[field] = missing
    else if (text.length > max) errors[field] = `Keep this under ${max} characters (now ${text.length}).`
  }

  if (!isOneOf(BUG_SEVERITIES, values.severity)) errors.severity = 'Choose a severity.'
  if (!isOneOf(TASK_PRIORITIES, values.priority)) errors.priority = 'Choose a priority.'
  if (values.environment && !isOneOf(BUG_ENVIRONMENTS, values.environment)) {
    errors.environment = 'Choose an environment.'
  }
  const browser = values.browserDevice.trim()
  if (browser.length > BUG_BROWSER_MAX) {
    errors.browserDevice = `Keep this under ${BUG_BROWSER_MAX} characters (now ${browser.length}).`
  }
  if (values.assigneeId && !allowedAssigneeIds.includes(values.assigneeId)) {
    errors.assigneeId = 'Choose someone on this project.'
  }
  return errors
}

/** Form strings to the API's shape. There is no reporter or key: the API sets both. */
export function toBugPayload(values) {
  return {
    title: values.title.trim(),
    description: values.description.trim(),
    stepsToReproduce: values.stepsToReproduce.trim(),
    expectedResult: values.expectedResult.trim(),
    actualResult: values.actualResult.trim(),
    severity: values.severity,
    priority: values.priority,
    environment: values.environment || null,
    browserDevice: values.browserDevice.trim(),
    assigneeId: values.assigneeId || null,
    relatedTaskId: values.relatedTaskId || null,
  }
}

/** Only the fields that changed (PATCH), or an empty object. */
export function changedBugFields(before, values) {
  const original = toBugPayload(bugFormValues(before))
  const current = toBugPayload(values)
  return Object.fromEntries(Object.entries(current).filter(([field, value]) => value !== original[field]))
}

/** Why the note for a workflow step can't be sent, or ''. */
export function validateTransitionNote(actionKey, note) {
  const text = note.trim()
  if (text.length > BUG_NOTE_MAX) return `Keep the note under ${BUG_NOTE_MAX} characters (now ${text.length}).`
  if (!text && getBugActionMeta(actionKey).note === 'required') {
    return {
      submit_for_qa: 'Describe the fix, so QA knows what to test.',
      pass_qa: 'Describe how you verified the fix.',
      fail_qa: 'Describe what still fails.',
      reopen: 'Explain why the bug is back.',
    }[actionKey]
  }
  return ''
}
