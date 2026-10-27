/*
 * MOCK DATA (Phase 4). Replaced by GET /api/projects/{id}/test-results.
 *
 * Test result shape (planned API contract):
 *   id, testCaseId, projectId,
 *   status: 'passed' | 'failed' | 'blocked'
 *   notes             actual result / what is blocking (required unless passed)
 *   evidence          [{ id, type: 'file' | 'link', name, url, contentType?, size? }]
 *   bugTaskId|null    failed: the bug handed to developers; passed retest: the fix it confirmed
 *   retestOfResultId|null  set when this run re-checks an earlier failure
 *   executedById, executedAt (ISO)
 *
 * A test case's current state is its newest result. Cases without results are "not run".
 */
import { hoursAgo, mockScreenshotSvg, mockStoredFile } from './mockHelpers.js'

const DAY = 24

function result(fields) {
  return {
    notes: '',
    evidence: [],
    bugTaskId: null,
    retestOfResultId: null,
    executedById: 'u-2',
    ...fields,
  }
}

export const mockTestResults = [
  // ---------- Customer Portal (WEB) ----------
  result({ id: 'r-1', testCaseId: 'tc-301', projectId: 'p-web', status: 'passed', executedAt: hoursAgo(19) }),
  result({ id: 'r-2', testCaseId: 'tc-302', projectId: 'p-web', status: 'passed', executedAt: hoursAgo(19) }),
  result({
    id: 'r-3',
    testCaseId: 'tc-305',
    projectId: 'p-web',
    status: 'failed',
    notes: 'With the postal code typed first, every address is suggested twice (two “1 Market St” rows). Typing the street first works.',
    bugTaskId: 't-147',
    executedAt: hoursAgo(20),
  }),
  result({
    id: 'r-4',
    testCaseId: 'tc-311',
    projectId: 'p-web',
    status: 'failed',
    notes: 'Safari 17: after selecting the saved card and entering the CVC, Pay now stays disabled. Chrome 130 works. Console error attached.',
    evidence: [
      {
        id: 'ev-1',
        ...mockStoredFile({
          name: 'saved-card-safari.svg',
          contentType: 'image/svg+xml',
          content: mockScreenshotSvg({ heading: 'Payment', message: 'Pay now stays disabled after entering the CVC' }),
        }),
      },
      {
        id: 'ev-2',
        ...mockStoredFile({
          name: 'safari-console.log',
          contentType: 'text/plain',
          content:
            "[Error] TypeError: undefined is not an object (evaluating 'savedCard.cvcElement.on')\n    at mountSavedCard (checkout.js:212)\n    at selectPaymentMethod (checkout.js:148)\n",
        }),
      },
    ],
    executedAt: hoursAgo(2),
  }),
  result({ id: 'r-5', testCaseId: 'tc-312', projectId: 'p-web', status: 'passed', executedAt: hoursAgo(19) }),
  result({
    id: 'r-6',
    testCaseId: 'tc-330',
    projectId: 'p-web',
    status: 'blocked',
    notes: 'Staging is still on the build before WEB-138, so the new validation isn’t there yet.',
    executedAt: hoursAgo(6),
  }),
  result({
    id: 'r-7',
    testCaseId: 'tc-331',
    projectId: 'p-web',
    status: 'failed',
    notes: 'Safari 17: the picker closes as soon as the next-month arrow is selected, so no date can be picked in another month. Chrome is fine.',
    bugTaskId: 't-145',
    executedAt: hoursAgo(30),
  }),
  result({
    id: 'r-8',
    testCaseId: 'tc-340',
    projectId: 'p-web',
    status: 'failed',
    notes: 'Focus skips the “Remember me” checkbox and the focus ring is invisible on the Sign in button.',
    bugTaskId: 't-129',
    executedAt: hoursAgo(10 * DAY),
  }),
  result({
    id: 'r-9',
    testCaseId: 'tc-340',
    projectId: 'p-web',
    status: 'passed',
    notes: 'Focus order and focus ring are correct now.',
    bugTaskId: 't-129',
    retestOfResultId: 'r-8',
    executedAt: hoursAgo(3 * DAY),
  }),
  result({
    id: 'r-10',
    testCaseId: 'tc-341',
    projectId: 'p-web',
    status: 'failed',
    notes: 'The link expired after about 12 hours: at +13h the page said “This link has expired”.',
    bugTaskId: 't-127',
    executedAt: hoursAgo(4 * DAY),
  }),
  result({ id: 'r-11', testCaseId: 'tc-342', projectId: 'p-web', status: 'passed', executedAt: hoursAgo(3 * DAY) }),

  // ---------- Payments API (PAY) ----------
  result({ id: 'r-20', testCaseId: 'tc-81', projectId: 'p-pay', status: 'passed', executedAt: hoursAgo(5) }),
  result({ id: 'r-21', testCaseId: 'tc-84', projectId: 'p-pay', status: 'passed', executedAt: hoursAgo(5) }),
  result({
    id: 'r-22',
    testCaseId: 'tc-88',
    projectId: 'p-pay',
    status: 'failed',
    notes: 'The second refund was 6.66 EUR, so only 9.99 EUR was refunded in total. JPY is correct.',
    bugTaskId: 't-p63',
    evidence: [
      {
        id: 'ev-3',
        ...mockStoredFile({
          name: 'refund-rounding.log',
          contentType: 'text/plain',
          content:
            'POST /refunds {"payment":"pay_9Qx2","amount":"3.333"} -> 201 {"amount":"3.33","currency":"EUR"}\nPOST /refunds {"payment":"pay_9Qx2"} -> 201 {"amount":"6.66","currency":"EUR"}\nGET /payments/pay_9Qx2 -> 200 {"amount_refunded":"9.99","amount":"10.00"}\n',
        }),
      },
    ],
    executedAt: hoursAgo(26),
  }),
  result({
    id: 'r-23',
    testCaseId: 'tc-90',
    projectId: 'p-pay',
    status: 'failed',
    notes: 'Two payment.succeeded calls arrived 31 seconds apart with the same event ID.',
    bugTaskId: 't-p61',
    executedAt: hoursAgo(2 * DAY),
  }),
  result({ id: 'r-24', testCaseId: 'tc-91', projectId: 'p-pay', status: 'passed', executedAt: hoursAgo(5) }),
  result({
    id: 'r-25',
    testCaseId: 'tc-92',
    projectId: 'p-pay',
    status: 'blocked',
    notes: 'The sandbox can’t make the merchant endpoint return 500 yet. Waiting for PAY-57.',
    executedAt: hoursAgo(1 * DAY),
  }),
]
