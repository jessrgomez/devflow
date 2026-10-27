/*
 * Validation rules for recording a test result: the result itself, the
 * evidence that can be attached, and the bug handed to developers when a
 * test fails. Pure functions, mirrored by the Spring Boot validation in Phase 6.
 */
import { TEST_RESULT_STATUSES } from '@/constants/qaMeta.js'
import { TASK_PRIORITIES } from '@/constants/taskMeta.js'
import { fileExtension, formatFileSize } from './evidence.js'
import { TASK_TITLE_MAX, TASK_TITLE_MIN } from './taskValidation.js'

export const RESULT_NOTES_MAX = 2000
export const EVIDENCE_MAX_ITEMS = 6
export const EVIDENCE_MAX_FILE_MB = 10
const EVIDENCE_MAX_FILE_BYTES = EVIDENCE_MAX_FILE_MB * 1024 * 1024

/** Screenshots, recordings, PDFs and logs. SVG isn't accepted because it can contain scripts. */
export const EVIDENCE_EXTENSIONS = ['png', 'jpg', 'jpeg', 'gif', 'webp', 'mp4', 'webm', 'mov', 'pdf', 'txt', 'log', 'har', 'json']
export const EVIDENCE_ACCEPT = EVIDENCE_EXTENSIONS.map((extension) => `.${extension}`).join(',')

/** Returns why a file can't be attached, or '' if it can. */
export function checkEvidenceFile(file) {
  if (!EVIDENCE_EXTENSIONS.includes(fileExtension(file.name))) {
    return `${file.name} can’t be attached. Use an image, video, PDF or text log.`
  }
  if (file.size > EVIDENCE_MAX_FILE_BYTES) {
    return `${file.name} is ${formatFileSize(file.size)}. Files can be up to ${EVIDENCE_MAX_FILE_MB} MB.`
  }
  return ''
}

/** Returns { url } for a valid http(s) link, or { error }. */
export function parseEvidenceLink(text) {
  const value = text.trim()
  if (!value) return { error: 'Paste a link first.' }

  let url
  try {
    url = new URL(value)
  } catch {
    return { error: 'Enter a full link, starting with https://' }
  }
  if (url.protocol !== 'https:' && url.protocol !== 'http:') {
    return { error: 'Only http and https links can be added.' }
  }
  return { url: url.href }
}

function validateBugTitle(value) {
  const title = value.trim()
  if (!title) return 'Enter a title for the bug.'
  if (title.length < TASK_TITLE_MIN) return `Use at least ${TASK_TITLE_MIN} characters.`
  if (title.length > TASK_TITLE_MAX) return `Keep the title under ${TASK_TITLE_MAX} characters (now ${title.length}).`
  return ''
}

/**
 * @param {Object} values   Raw form values.
 *   handoff: 'create' | 'link' | 'none' (only used when the result is failed)
 * @param {Object} context
 * @param {string[]} context.memberIds   People a new bug can be assigned to.
 * @param {string[]} context.bugTaskIds  Bugs that can be linked.
 */
export function validateTestResultForm(values, { memberIds = [], bugTaskIds = [] } = {}) {
  const errors = {}
  const notes = values.notes.trim()

  if (!TEST_RESULT_STATUSES.some((item) => item.key === values.status)) errors.status = 'Choose a result.'

  if (values.status === 'failed' && !notes) {
    errors.notes = 'Describe what happened instead of the expected result.'
  } else if (values.status === 'blocked' && !notes) {
    errors.notes = 'Describe what is blocking this test.'
  } else if (notes.length > RESULT_NOTES_MAX) {
    errors.notes = `Keep this under ${RESULT_NOTES_MAX} characters (now ${notes.length}).`
  }

  if (values.status === 'failed' && values.handoff === 'create') {
    const titleError = validateBugTitle(values.bugTitle)
    if (titleError) errors.bugTitle = titleError
    if (!TASK_PRIORITIES.some((item) => item.key === values.bugPriority)) errors.bugPriority = 'Choose a priority.'
    if (values.bugAssigneeId && !memberIds.includes(values.bugAssigneeId)) {
      errors.bugAssigneeId = 'Choose someone on this project.'
    }
  }

  if (values.status === 'failed' && values.handoff === 'link') {
    if (!values.bugTaskId) errors.bugTaskId = 'Choose the bug to link.'
    else if (!bugTaskIds.includes(values.bugTaskId)) errors.bugTaskId = 'Choose a bug in this project.'
  }

  return errors
}

function toHandoff(values) {
  if (values.status !== 'failed') return null
  if (values.handoff === 'create') {
    return {
      type: 'create',
      title: values.bugTitle.trim(),
      priority: values.bugPriority,
      assigneeId: values.bugAssigneeId || null,
    }
  }
  if (values.handoff === 'link') return { type: 'link', taskId: values.bugTaskId, reopen: values.reopenBug }
  return null
}

/**
 * Converts the form into the shape the QA service expects.
 * `evidence` is the form's list: { type: 'file', file } | { type: 'link', url, name }.
 */
export function toTestResultPayload(values, evidence) {
  return {
    status: values.status,
    notes: values.notes.trim(),
    files: evidence.filter((item) => item.type === 'file').map((item) => item.file),
    links: evidence.filter((item) => item.type === 'link').map(({ url, name }) => ({ url, name })),
    handoff: toHandoff(values),
    closeBug: values.status === 'passed' && values.closeBug,
  }
}
