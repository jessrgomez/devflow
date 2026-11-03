/*
 * Rules for the "New channel" form. Pure functions, mirrored by the backend
 * in Phase 6. Returns { fieldName: message }; an empty object means valid.
 */

export const CHANNEL_NAME_MIN = 2
export const CHANNEL_NAME_MAX = 30
export const CHANNEL_DESCRIPTION_MAX = 200
const CHANNEL_NAME_PATTERN = /^[a-z0-9]+(?:-[a-z0-9]+)*$/

/** Names used in chat URLs (/chat/WEB/tickets/WEB-142), so no channel can take them. */
const RESERVED_CHANNEL_NAMES = ['tickets']

/** What the name field turns typing into: "#Release Notes" -> "release-notes". */
export function normalizeChannelName(text) {
  return text
    .toLowerCase()
    .replace(/^#+/, '')
    .replace(/[\s_]+/g, '-')
    .replace(/[^a-z0-9-]/g, '')
    .replace(/-{2,}/g, '-')
}

/**
 * @param {Object} values   { name, description }
 * @param {Object} context
 * @param {string[]} context.existingNames  Channel names already in the project.
 */
export function validateChannelForm(values, { existingNames = [] } = {}) {
  const errors = {}
  const name = values.name.trim()

  if (!name) {
    errors.name = 'Enter a channel name.'
  } else if (name.length < CHANNEL_NAME_MIN || name.length > CHANNEL_NAME_MAX) {
    errors.name = `Use ${CHANNEL_NAME_MIN} to ${CHANNEL_NAME_MAX} characters.`
  } else if (!CHANNEL_NAME_PATTERN.test(name)) {
    errors.name = 'Use lowercase letters and numbers, separated by single hyphens (like release-notes).'
  } else if (RESERVED_CHANNEL_NAMES.includes(name)) {
    errors.name = `“${name}” is reserved. Choose another name.`
  } else if (existingNames.includes(name)) {
    errors.name = `#${name} already exists in this project.`
  }

  if (values.description.trim().length > CHANNEL_DESCRIPTION_MAX) {
    errors.description = `Keep the description under ${CHANNEL_DESCRIPTION_MAX} characters.`
  }
  return errors
}

/**
 * values: { name, description, isPrivate?, memberIds? }. A private channel is sent with the chosen
 * members (the API adds its creator); a public one is open to the whole project.
 */
export function toChannelPayload(values) {
  const payload = { name: values.name.trim(), description: values.description.trim() }
  return values.isPrivate ? { ...payload, isPrivate: true, memberIds: [...(values.memberIds ?? [])] } : payload
}

/** Who sees a channel: everyone on the project for a public one, its members for a private one. */
export function canSeeChannel(channel, userId) {
  return !channel.isPrivate || (channel.memberIds ?? []).includes(userId)
}
