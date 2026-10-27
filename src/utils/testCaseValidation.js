/*
 * Validation rules for the test case form. Pure functions, mirrored by the
 * Spring Boot validation in Phase 6. Returns { fieldName: message }; empty means valid.
 * Step errors use keys like "steps.0.action" so each input can show its own message.
 */
import { TASK_PRIORITIES } from '@/constants/taskMeta.js'

export const TEST_CASE_TITLE_MIN = 3
export const TEST_CASE_TITLE_MAX = 120
export const SUITE_MAX = 40
export const PRECONDITIONS_MAX = 1000
export const STEP_TEXT_MAX = 500
export const STEPS_MAX = 20

/**
 * @param {Object} values   Raw form values (strings from inputs, steps as [{ action, expected }]).
 * @param {Object} context
 * @param {string[]} context.allowedTaskIds  Tasks in the test case's project.
 */
export function validateTestCaseForm(values, { allowedTaskIds = [] } = {}) {
  const errors = {}
  const title = values.title.trim()
  const suite = values.suite.trim()

  if (!title) {
    errors.title = 'Enter a title.'
  } else if (title.length < TEST_CASE_TITLE_MIN) {
    errors.title = `Use at least ${TEST_CASE_TITLE_MIN} characters.`
  } else if (title.length > TEST_CASE_TITLE_MAX) {
    errors.title = `Keep the title under ${TEST_CASE_TITLE_MAX} characters (now ${title.length}).`
  }

  if (!suite) {
    errors.suite = 'Enter a suite, for example “Checkout”.'
  } else if (suite.length > SUITE_MAX) {
    errors.suite = `Keep the suite name under ${SUITE_MAX} characters.`
  }

  if (!TASK_PRIORITIES.some((item) => item.key === values.priority)) errors.priority = 'Choose a priority.'

  if (values.taskId && !allowedTaskIds.includes(values.taskId)) {
    errors.taskId = 'Choose a task in this project.'
  }

  if (values.preconditions.length > PRECONDITIONS_MAX) {
    errors.preconditions = `Keep the preconditions under ${PRECONDITIONS_MAX} characters (now ${values.preconditions.length}).`
  }

  if (values.steps.length === 0) {
    errors.steps = 'Add at least one step.'
  } else if (values.steps.length > STEPS_MAX) {
    errors.steps = `A test case can have up to ${STEPS_MAX} steps.`
  }

  values.steps.forEach((step, index) => {
    for (const field of ['action', 'expected']) {
      const text = step[field].trim()
      if (!text) {
        errors[`steps.${index}.${field}`] =
          field === 'action' ? 'Describe what to do.' : 'Describe the expected result.'
      } else if (text.length > STEP_TEXT_MAX) {
        errors[`steps.${index}.${field}`] = `Keep this under ${STEP_TEXT_MAX} characters (now ${text.length}).`
      }
    }
  })

  return errors
}

/** Converts form strings into the shape the QA service expects. */
export function toTestCasePayload(values) {
  return {
    title: values.title.trim(),
    suite: values.suite.trim(),
    priority: values.priority,
    taskId: values.taskId || null,
    preconditions: values.preconditions.trim(),
    steps: values.steps.map((step) => ({ action: step.action.trim(), expected: step.expected.trim() })),
  }
}
