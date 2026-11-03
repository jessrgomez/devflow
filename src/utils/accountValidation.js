/*
 * Rules for passwords and new accounts. Same limits and messages as the API
 * (backend: auth/PasswordRules.java, user/AccountService.java), so the form
 * catches problems before sending; the API checks again either way.
 */
import { ROLES } from '@/constants/roles.js'

export const PASSWORD_MIN = 10
export const PASSWORD_MAX = 64
const PASSWORD_MAX_BYTES = 72 // BCrypt ignores anything after 72 bytes
const NAME_MIN = 2
const NAME_MAX = 80
const EMAIL_MAX = 160
const TITLE_MAX = 80
const EMAIL_PATTERN = /^[^@\s]+@[^@\s]+\.[^@\s]+$/

const characterCount = (text) => [...text].length

/** The message for a password that breaks a rule, or '' if it's fine. */
export function passwordError(password, email = '') {
  if (!password) return 'Enter a password.'
  if (characterCount(password) < PASSWORD_MIN) return `Use at least ${PASSWORD_MIN} characters.`
  if (characterCount(password) > PASSWORD_MAX || new TextEncoder().encode(password).length > PASSWORD_MAX_BYTES) {
    return `Use at most ${PASSWORD_MAX} characters.`
  }
  if (email && password.toLowerCase() === email.trim().toLowerCase()) {
    return "Don't use your email address as your password."
  }
  return ''
}

export function validateSignIn({ email, password }) {
  const errors = {}
  if (!email.trim()) errors.email = 'Enter your email address.'
  if (!password) errors.password = 'Enter your password.'
  return errors
}

export function validatePasswordChange({ currentPassword, newPassword, confirmPassword }, email) {
  const errors = {}
  if (!currentPassword) errors.currentPassword = 'Enter your current password.'
  const problem = passwordError(newPassword, email)
  if (problem) {
    errors.newPassword = problem
  } else if (newPassword === currentPassword) {
    errors.newPassword = "Choose a password that's different from your current one."
  }
  if (!errors.newPassword && confirmPassword !== newPassword) {
    errors.confirmPassword = "The passwords don't match."
  }
  return errors
}

/** @param {Array} existingAccounts  To catch an email that's already used. */
export function validateNewAccount(values, existingAccounts) {
  const errors = {}
  const name = values.name.trim()
  const email = values.email.trim().toLowerCase()

  if (!name) errors.name = 'Enter a name.'
  else if (name.length < NAME_MIN) errors.name = `Use at least ${NAME_MIN} characters.`
  else if (name.length > NAME_MAX) errors.name = `Keep the name under ${NAME_MAX} characters.`

  if (!email) errors.email = 'Enter an email address.'
  else if (email.length > EMAIL_MAX || !EMAIL_PATTERN.test(email)) {
    errors.email = 'Enter a valid email address, like name@company.com.'
  } else if (existingAccounts.some((account) => account.email?.toLowerCase() === email)) {
    errors.email = 'Someone in this workspace already uses this email.'
  }

  if (values.title.trim().length > TITLE_MAX) errors.title = `Keep the job title under ${TITLE_MAX} characters.`
  if (!ROLES.some((role) => role.key === values.role)) errors.role = 'Choose a role.'

  const problem = passwordError(values.password, email)
  if (problem) errors.password = problem
  return errors
}

/**
 * A random temporary password for an admin to share (16 characters from an
 * alphabet without look-alikes such as 0/O and 1/l), from the browser's
 * cryptographic random number generator.
 */
export function generateTemporaryPassword(length = 16) {
  const alphabet = 'abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789'
  // Rejection sampling keeps every character equally likely.
  const limit = 256 - (256 % alphabet.length)
  const result = []
  while (result.length < length) {
    for (const byte of crypto.getRandomValues(new Uint8Array(length * 2))) {
      if (byte < limit && result.length < length) result.push(alphabet[byte % alphabet.length])
    }
  }
  return result.join('')
}
