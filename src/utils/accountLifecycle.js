/*
 * Where an account is in the removal policy, for the Team page. The API decides
 * eligibility (eligibleForRemoval, removableFrom) and enforces it; this only
 * turns it into the words shown next to the account. Pure functions.
 */

/** Accounts can be removed this many days after they're deactivated (backend AccountLifecycle). */
export const REMOVAL_AFTER_DAYS = 30

export const ELIGIBLE_MESSAGE = 'This account has been deactivated for over 30 days and is now eligible for removal.'

const DAY_MS = 24 * 60 * 60 * 1000
const dateFormat = new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric', year: 'numeric' })

/** "Oct 31, 2026" */
export function formatAccountDate(iso) {
  return dateFormat.format(new Date(iso))
}

/** Whole days left until `removableFrom` (rounded up, never below 0). */
export function daysUntilRemovable(removableFrom, now = new Date()) {
  return Math.max(0, Math.ceil((Date.parse(removableFrom) - now.getTime()) / DAY_MS))
}

/**
 * { state, message } for an account:
 *   active     (no message)
 *   waiting    deactivated less than 30 days ago: when it can be removed
 *   eligible   deactivated 30+ days ago: the eligibility message
 *   removed    when it was removed
 */
export function describeLifecycle(account, now = new Date()) {
  if (account.removedAt) {
    return { state: 'removed', message: `Removed on ${formatAccountDate(account.removedAt)}.` }
  }
  if (account.active) return { state: 'active', message: '' }
  if (account.eligibleForRemoval) return { state: 'eligible', message: ELIGIBLE_MESSAGE }

  const since = account.deactivatedAt ? `Deactivated on ${formatAccountDate(account.deactivatedAt)}. ` : ''
  if (!account.removableFrom) return { state: 'waiting', message: since.trim() }
  const days = daysUntilRemovable(account.removableFrom, now)
  return {
    state: 'waiting',
    message: `${since}Can be removed from ${formatAccountDate(account.removableFrom)} (in ${days} ${days === 1 ? 'day' : 'days'}).`,
  }
}
