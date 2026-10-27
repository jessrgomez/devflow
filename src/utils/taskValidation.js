/*
 * Validation rules for the task form. Pure functions, so the same rules can
 * be unit tested and mirrored by the Spring Boot validation in Phase 6.
 * Returns an object of { fieldName: message }; an empty object means valid.
 */
import { TASK_PRIORITIES, TASK_STATUSES, TASK_TYPES } from '@/constants/taskMeta.js'
import { daysUntil } from './dates.js'

export const TASK_TITLE_MIN = 3
export const TASK_TITLE_MAX = 120
export const TASK_DESCRIPTION_MAX = 2000
export const STORY_POINT_OPTIONS = [1, 2, 3, 5, 8, 13]

const isOneOf = (list, key) => list.some((item) => item.key === key)
const DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/

function isValidDateString(value) {
  if (!DATE_PATTERN.test(value)) return false
  const [year, month, day] = value.split('-').map(Number)
  const date = new Date(year, month - 1, day)
  return date.getFullYear() === year && date.getMonth() === month - 1 && date.getDate() === day
}

/**
 * @param {Object} values   Raw form values (strings from inputs).
 * @param {Object} context
 * @param {boolean} context.isNew          New tasks can't have a due date in the past.
 * @param {string[]} context.allowedAssigneeIds
 */
export function validateTaskForm(values, { isNew, allowedAssigneeIds = [] }) {
  const errors = {}
  const title = values.title.trim()

  if (!title) {
    errors.title = 'Enter a title.'
  } else if (title.length < TASK_TITLE_MIN) {
    errors.title = `Use at least ${TASK_TITLE_MIN} characters.`
  } else if (title.length > TASK_TITLE_MAX) {
    errors.title = `Keep the title under ${TASK_TITLE_MAX} characters (now ${title.length}).`
  }

  if (!values.projectId) errors.projectId = 'Choose a project.'
  if (!isOneOf(TASK_TYPES, values.type)) errors.type = 'Choose a type.'
  if (!isOneOf(TASK_STATUSES, values.status)) errors.status = 'Choose a status.'
  if (!isOneOf(TASK_PRIORITIES, values.priority)) errors.priority = 'Choose a priority.'

  if (values.assigneeId && !allowedAssigneeIds.includes(values.assigneeId)) {
    errors.assigneeId = 'Choose someone on this project.'
  }

  if (values.dueDate) {
    if (!isValidDateString(values.dueDate)) {
      errors.dueDate = 'Enter a valid date.'
    } else if (isNew && daysUntil(values.dueDate) < 0) {
      errors.dueDate = 'The due date can’t be in the past.'
    }
  }

  if (values.description.length > TASK_DESCRIPTION_MAX) {
    errors.description = `Keep the description under ${TASK_DESCRIPTION_MAX} characters (now ${values.description.length}).`
  }

  return errors
}

/** Converts form strings into the shape the task service expects. */
export function toTaskPayload(values) {
  return {
    title: values.title.trim(),
    description: values.description.trim(),
    type: values.type,
    status: values.status,
    priority: values.priority,
    assigneeId: values.assigneeId || null,
    dueDate: values.dueDate || null,
    storyPoints: values.storyPoints === '' ? null : Number(values.storyPoints),
  }
}
