import { describe, expect, it } from 'vitest'
import { ELIGIBLE_MESSAGE, daysUntilRemovable, describeLifecycle } from './accountLifecycle.js'

const DAY = 24 * 60 * 60 * 1000
const now = new Date('2026-10-29T12:00:00.000Z')
const iso = (msFromNow) => new Date(now.getTime() + msFromNow).toISOString()

/** A deactivated account as the API returns it, deactivated `daysAgo` days ago. */
function deactivated(daysAgo, eligibleForRemoval) {
  return {
    active: false,
    removedAt: null,
    deactivatedAt: iso(-daysAgo * DAY),
    removableFrom: iso((30 - daysAgo) * DAY),
    eligibleForRemoval,
  }
}

describe('account lifecycle text', () => {
  it('says nothing for active accounts', () => {
    expect(describeLifecycle({ active: true }, now)).toEqual({ state: 'active', message: '' })
  })

  it('29 days after deactivation: not eligible, removable tomorrow', () => {
    const result = describeLifecycle(deactivated(29, false), now)
    expect(result.state).toBe('waiting')
    expect(result.message).toBe('Deactivated on Sep 30, 2026. Can be removed from Oct 30, 2026 (in 1 day).')
  })

  it('30 days after deactivation: eligible, with the policy’s exact wording', () => {
    expect(describeLifecycle(deactivated(30, true), now)).toEqual({ state: 'eligible', message: ELIGIBLE_MESSAGE })
    expect(ELIGIBLE_MESSAGE).toBe(
      'This account has been deactivated for over 30 days and is now eligible for removal.',
    )
  })

  it('follows the server’s decision, not the browser clock', () => {
    // The server said not yet (e.g. the browser clock is ahead): don't offer removal.
    expect(describeLifecycle(deactivated(31, false), now).state).toBe('waiting')
  })

  it('shows when a removed account was removed', () => {
    expect(describeLifecycle({ active: false, removedAt: '2026-10-20T09:00:00.000Z' }, now)).toEqual({
      state: 'removed',
      message: 'Removed on Oct 20, 2026.',
    })
  })

  it('counts days left, rounded up and never negative', () => {
    expect(daysUntilRemovable(iso(DAY + 1), now)).toBe(2)
    expect(daysUntilRemovable(iso(DAY), now)).toBe(1)
    expect(daysUntilRemovable(iso(-5 * DAY), now)).toBe(0)
  })
})
