/*
 * Dev → QA handoff form rules. The API checks the same rules with the same messages
 * (backend HandoffValidator).
 */
import { ENVIRONMENTS } from '@/constants/releaseMeta.js'

export const HANDOFF_TEXT_MAX = 2000
export const HANDOFF_NOTES_MAX = 1000

/** Where QA can test: every environment but production. */
export const HANDOFF_ENVIRONMENTS = ENVIRONMENTS.filter((environment) => environment.key !== 'production')

/** @param {{ whatChanged, howToTest, environment, notes }} values */
export function validateHandoffForm(values) {
  const errors = {}
  const whatChanged = values.whatChanged.trim()
  const howToTest = values.howToTest.trim()
  if (!whatChanged) errors.whatChanged = 'Say what changed, so QA knows what to look at.'
  else if (whatChanged.length > HANDOFF_TEXT_MAX) errors.whatChanged = `Keep it under ${HANDOFF_TEXT_MAX} characters.`
  if (!howToTest) errors.howToTest = 'Say how to test it: the steps, or the screen to open.'
  else if (howToTest.length > HANDOFF_TEXT_MAX) errors.howToTest = `Keep it under ${HANDOFF_TEXT_MAX} characters.`
  if (values.environment && !HANDOFF_ENVIRONMENTS.some((environment) => environment.key === values.environment)) {
    errors.environment = 'Choose development, staging or uat, or leave it empty.'
  }
  if (values.notes.trim().length > HANDOFF_NOTES_MAX) {
    errors.notes = `Keep the notes under ${HANDOFF_NOTES_MAX} characters.`
  }
  return errors
}

export function toHandoffPayload(values) {
  return {
    whatChanged: values.whatChanged.trim(),
    howToTest: values.howToTest.trim(),
    environment: values.environment || null,
    notes: values.notes.trim(),
  }
}

/**
 * A first draft of "what changed" from the task's pull requests (open and merged, newest first),
 * so the developer starts from something: "- #42 Add invoice table".
 */
export function draftWhatChanged(links) {
  return links
    .filter((link) => link.kind === 'pull_request' && link.state !== 'closed')
    .sort((a, b) => b.updatedAt.localeCompare(a.updatedAt))
    .map((link) => `- #${link.externalId} ${link.title}`.trim())
    .join('\n')
}
