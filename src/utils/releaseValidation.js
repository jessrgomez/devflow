/*
 * Release and deployment form rules. The API checks the same rules with the
 * same messages (backend ReleaseValidator and DeploymentValidator).
 */
import { ENVIRONMENTS } from '@/constants/releaseMeta.js'
import { parseLocalDate } from './dates.js'

export const RELEASE_VERSION_MAX = 30
export const RELEASE_NAME_MAX = 80
export const RELEASE_DESCRIPTION_MAX = 2000
export const DEPLOYMENT_NOTES_MAX = 500
const VERSION_PATTERN = /^[0-9A-Za-z][0-9A-Za-z.+_-]*$/
const COMMIT_SHA_PATTERN = /^[0-9a-f]{7,40}$/

/** "V2.14.0" and "2.14.0" are the same release (CI often tags with a leading v). */
export function normalizeVersion(version) {
  const lower = String(version ?? '').trim().toLowerCase()
  return /^v\d/.test(lower) ? lower.slice(1) : lower
}

/**
 * @param {{ version, name, description, targetDate }} values  Form values (strings).
 * @param {{ otherVersions?: string[] }} options  The project's other release versions.
 * @returns {Object} { fieldName: message } (empty when valid)
 */
export function validateReleaseForm(values, { otherVersions = [] } = {}) {
  const errors = {}
  const version = values.version.trim()
  if (!version) errors.version = 'Enter a version.'
  else if (version.length > RELEASE_VERSION_MAX) errors.version = `Keep the version under ${RELEASE_VERSION_MAX} characters.`
  else if (!VERSION_PATTERN.test(version)) errors.version = 'Use letters, digits, dots and dashes, like 2.14.0.'
  else if (otherVersions.some((other) => normalizeVersion(other) === normalizeVersion(version))) {
    errors.version = `This project already has a release ${version}.`
  }

  if (values.name.trim().length > RELEASE_NAME_MAX) errors.name = `Keep the name under ${RELEASE_NAME_MAX} characters.`
  if (values.description.trim().length > RELEASE_DESCRIPTION_MAX) {
    errors.description = `Keep the notes under ${RELEASE_DESCRIPTION_MAX} characters.`
  }
  if (values.targetDate && !isValidDate(values.targetDate)) errors.targetDate = 'Enter a valid date.'
  return errors
}

export function toReleasePayload(values) {
  return {
    version: values.version.trim(),
    name: values.name.trim(),
    description: values.description.trim(),
    targetDate: values.targetDate || null,
  }
}

/** A real calendar date in "YYYY-MM-DD" (what a date input gives). */
function isValidDate(text) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(text)) return false
  const date = parseLocalDate(text)
  const [year, month, day] = text.split('-').map(Number)
  return date.getFullYear() === year && date.getMonth() === month - 1 && date.getDate() === day
}

function isWebLink(text) {
  try {
    const url = new URL(text)
    return url.protocol === 'https:' || url.protocol === 'http:'
  } catch {
    return false
  }
}

/** @param {{ environment, status, commitSha, url, notes }} values */
export function validateDeploymentForm(values) {
  const errors = {}
  if (!ENVIRONMENTS.some((environment) => environment.key === values.environment)) {
    errors.environment = 'Choose development, staging, uat or production.'
  }
  if (!['succeeded', 'failed'].includes(values.status)) {
    errors.status = 'Choose whether the deployment succeeded or failed.'
  }
  const sha = values.commitSha.trim().toLowerCase()
  if (sha && !COMMIT_SHA_PATTERN.test(sha)) errors.commitSha = 'Enter a commit SHA: 7 to 40 letters a–f and digits.'
  const url = values.url.trim()
  if (url && !isWebLink(url)) errors.url = 'Enter a full link, starting with https://'
  if (values.notes.trim().length > DEPLOYMENT_NOTES_MAX) {
    errors.notes = `Keep the notes under ${DEPLOYMENT_NOTES_MAX} characters.`
  }
  return errors
}

export function toDeploymentPayload(values) {
  return {
    environment: values.environment,
    status: values.status,
    commitSha: values.commitSha.trim().toLowerCase() || null,
    url: values.url.trim() || null,
    notes: values.notes.trim(),
  }
}
