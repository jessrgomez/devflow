/*
 * MOCK DATA (Phase 4). Replaced by GET /api/projects/{id}/test-cases.
 *
 * Test case shape (planned API contract):
 *   id, key ('TC-311', unique within the project), projectId, suite, title,
 *   priority: 'critical' | 'high' | 'medium' | 'low'
 *   taskId|null      the task or story this case tests
 *   preconditions    free text, may be empty
 *   steps            [{ action, expected }], in order
 *   createdById, createdAt, updatedAt (ISO)
 *
 * The latest result is not stored here: it comes from the test results.
 * "Field Service App" has no test cases, to show the empty state.
 */
import { hoursAgo } from './mockHelpers.js'

const DAY = 24

function testCase(fields) {
  return {
    preconditions: '',
    createdById: 'u-2',
    createdAt: hoursAgo(20 * DAY),
    updatedAt: hoursAgo(20 * DAY),
    ...fields,
  }
}

export const mockTestCases = [
  // ---------- Customer Portal (WEB) ----------
  testCase({
    id: 'tc-301',
    key: 'TC-301',
    projectId: 'p-web',
    suite: 'Checkout',
    title: 'Guest checkout with a new card',
    priority: 'critical',
    taskId: 't-136',
    preconditions: 'Signed out. Cart contains at least one item.',
    steps: [
      { action: 'Open the cart and choose “Check out as guest”.', expected: 'The payment step opens without asking to sign in.' },
      { action: 'Enter test card 4242 4242 4242 4242, any future expiry and CVC 123.', expected: 'The card is accepted and the Pay button is enabled.' },
      { action: 'Select Pay now.', expected: 'The confirmation page shows an order number.' },
    ],
  }),
  testCase({
    id: 'tc-302',
    key: 'TC-302',
    projectId: 'p-web',
    suite: 'Checkout',
    title: 'Apply a promo code at checkout',
    priority: 'medium',
    taskId: 't-136',
    steps: [
      { action: 'Add an item and enter promo code AUTUMN10 in the order summary.', expected: 'A 10% discount line appears and the total updates.' },
      { action: 'Enter an expired code, SPRING5.', expected: '“This code has expired” is shown and the total doesn’t change.' },
    ],
  }),
  testCase({
    id: 'tc-305',
    key: 'TC-305',
    projectId: 'p-web',
    suite: 'Checkout',
    title: 'Billing address autocomplete suggests each address once',
    priority: 'high',
    taskId: 't-136',
    steps: [
      { action: 'In the billing address, type postal code 94103 first.', expected: 'Nothing is suggested yet.' },
      { action: 'Type “Market St” in the street field.', expected: 'Each matching address is suggested exactly once.' },
    ],
  }),
  testCase({
    id: 'tc-311',
    key: 'TC-311',
    projectId: 'p-web',
    suite: 'Checkout',
    title: 'Pay with a saved card',
    priority: 'critical',
    taskId: 't-136',
    preconditions: 'Signed in as a customer with a saved Visa card. Run on Chrome and Safari.',
    steps: [
      { action: 'Add an item to the cart and open checkout.', expected: 'The saved card is listed under Payment method.' },
      { action: 'Select the saved card.', expected: 'Only the CVC field is requested.' },
      { action: 'Enter CVC 123 and select Pay now.', expected: 'The confirmation page shows an order number.' },
    ],
  }),
  testCase({
    id: 'tc-312',
    key: 'TC-312',
    projectId: 'p-web',
    suite: 'Checkout',
    title: 'Declined card shows a clear error',
    priority: 'high',
    taskId: 't-136',
    steps: [
      { action: 'Pay with test card 4000 0000 0000 0002.', expected: '“Your card was declined” is shown next to the card field.' },
      { action: 'Change the card to 4242 4242 4242 4242 and pay again.', expected: 'The payment succeeds without reloading the page.' },
    ],
  }),
  testCase({
    id: 'tc-320',
    key: 'TC-320',
    projectId: 'p-web',
    suite: 'Invoices',
    title: 'Invoice list loads the first page of 20 invoices',
    priority: 'high',
    taskId: 't-133',
    preconditions: 'Customer account with at least 45 invoices.',
    steps: [
      { action: 'Open Billing → Invoices.', expected: 'The 20 newest invoices are shown, newest first.' },
    ],
    createdAt: hoursAgo(2 * DAY),
    updatedAt: hoursAgo(2 * DAY),
  }),
  testCase({
    id: 'tc-321',
    key: 'TC-321',
    projectId: 'p-web',
    suite: 'Invoices',
    title: 'Load more invoices',
    priority: 'medium',
    taskId: 't-133',
    preconditions: 'Customer account with at least 45 invoices.',
    steps: [
      { action: 'Scroll to the end of the invoice list and select “Load more”.', expected: 'The next 20 invoices are added below, with no duplicates.' },
      { action: 'Select “Load more” until the end of the list.', expected: 'The button is replaced by “All invoices loaded”.' },
    ],
    createdAt: hoursAgo(2 * DAY),
    updatedAt: hoursAgo(2 * DAY),
  }),
  testCase({
    id: 'tc-322',
    key: 'TC-322',
    projectId: 'p-web',
    suite: 'Invoices',
    title: 'Invoice history table stacks on small screens',
    priority: 'medium',
    taskId: 't-142',
    steps: [
      { action: 'Open the invoice history at 375px wide.', expected: 'Each invoice is shown as a stacked card with date, amount and status.' },
      { action: 'Sort by amount.', expected: 'Cards are reordered from highest to lowest amount.' },
    ],
    createdById: 'u-1',
    createdAt: hoursAgo(1 * DAY),
    updatedAt: hoursAgo(1 * DAY),
  }),
  testCase({
    id: 'tc-330',
    key: 'TC-330',
    projectId: 'p-web',
    suite: 'Account settings',
    title: 'Inline error for an invalid phone number',
    priority: 'medium',
    taskId: 't-138',
    steps: [
      { action: 'In Account settings, enter “12ab” as the phone number and leave the field.', expected: '“Enter a valid phone number” appears under the field.' },
      { action: 'Correct the number and save.', expected: 'The error disappears and “Settings saved” is shown.' },
    ],
  }),
  testCase({
    id: 'tc-331',
    key: 'TC-331',
    projectId: 'p-web',
    suite: 'Account settings',
    title: 'Change the billing date with the date picker',
    priority: 'high',
    taskId: null,
    preconditions: 'Run on Safari 17 and Chrome.',
    steps: [
      { action: 'Open Account settings and select the billing date field.', expected: 'The calendar opens on the current billing date.' },
      { action: 'Select the next-month arrow.', expected: 'The calendar shows the next month and stays open.' },
      { action: 'Pick the 15th and save.', expected: 'The new billing date is shown in the field.' },
    ],
  }),
  testCase({
    id: 'tc-340',
    key: 'TC-340',
    projectId: 'p-web',
    suite: 'Sign-in',
    title: 'Sign in using only the keyboard',
    priority: 'high',
    taskId: 't-129',
    steps: [
      { action: 'Tab through the sign-in page.', expected: 'Focus moves through email, password, “Remember me”, Sign in and “Forgot password” in that order, always visible.' },
      { action: 'Enter valid credentials and press Enter.', expected: 'You are signed in and land on the dashboard.' },
    ],
  }),
  testCase({
    id: 'tc-341',
    key: 'TC-341',
    projectId: 'p-web',
    suite: 'Sign-in',
    title: 'Password reset link works for 24 hours',
    priority: 'high',
    taskId: null,
    preconditions: 'Test account with access to its mailbox. The clock override is enabled on staging.',
    steps: [
      { action: 'Request a password reset and open the email.', expected: 'The email says the link is valid for 24 hours.' },
      { action: 'Move the staging clock forward 23 hours and open the link.', expected: 'The “Choose a new password” page opens.' },
      { action: 'Move the clock forward another 2 hours and open the link again.', expected: '“This link has expired” is shown with a button to request a new one.' },
    ],
  }),
  testCase({
    id: 'tc-342',
    key: 'TC-342',
    projectId: 'p-web',
    suite: 'Sign-in',
    title: 'Screen reader announces sign-in errors',
    priority: 'medium',
    taskId: 't-129',
    steps: [
      { action: 'With VoiceOver on, submit the form with a wrong password.', expected: '“Email or password is incorrect” is announced once.' },
    ],
  }),

  // ---------- Payments API (PAY) ----------
  testCase({
    id: 'tc-81',
    key: 'TC-81',
    projectId: 'p-pay',
    suite: 'Refunds',
    title: 'Full refund returns the whole captured amount',
    priority: 'critical',
    taskId: null,
    preconditions: 'A captured payment of 49.90 EUR in the sandbox.',
    steps: [
      { action: 'POST /refunds with the payment ID and no amount.', expected: '201 Created, refund amount 49.90 EUR, status “pending”.' },
      { action: 'Wait for the refund.succeeded webhook.', expected: 'The payment status is “refunded”.' },
    ],
  }),
  testCase({
    id: 'tc-82',
    key: 'TC-82',
    projectId: 'p-pay',
    suite: 'Refunds',
    title: 'Repeated refund request with the same Idempotency-Key',
    priority: 'high',
    taskId: 't-p58',
    steps: [
      { action: 'POST /refunds with header Idempotency-Key: test-82.', expected: '201 Created with a refund ID.' },
      { action: 'Repeat the same request within 24 hours.', expected: 'The same response and refund ID are returned; no second refund is created.' },
    ],
    createdById: 'u-3',
  }),
  testCase({
    id: 'tc-84',
    key: 'TC-84',
    projectId: 'p-pay',
    suite: 'Refunds',
    title: 'Refund above the captured amount is rejected',
    priority: 'high',
    taskId: null,
    steps: [
      { action: 'POST /refunds for 60.00 EUR on a 49.90 EUR payment.', expected: '422 with error code refund_exceeds_capture.' },
    ],
  }),
  testCase({
    id: 'tc-88',
    key: 'TC-88',
    projectId: 'p-pay',
    suite: 'Refunds',
    title: 'Partial refund rounds to the currency’s minor unit',
    priority: 'high',
    taskId: null,
    steps: [
      { action: 'Refund one third of a 10.00 EUR payment (3.333…).', expected: 'The refund amount is 3.33 EUR.' },
      { action: 'Refund the rest of the payment.', expected: 'The second refund is 6.67 EUR and the total refunded is exactly 10.00 EUR.' },
      { action: 'Repeat with a 1000 JPY payment.', expected: 'Amounts are whole yen (333 and 667).' },
    ],
  }),
  testCase({
    id: 'tc-90',
    key: 'TC-90',
    projectId: 'p-pay',
    suite: 'Webhooks',
    title: 'Webhook is delivered once after a gateway timeout',
    priority: 'critical',
    taskId: null,
    preconditions: 'Merchant webhook endpoint pointed at the request inspector.',
    steps: [
      { action: 'Create a payment with the sandbox flag simulate_timeout=30s.', expected: 'The API returns 202 and retries in the background.' },
      { action: 'Check the request inspector after 2 minutes.', expected: 'Exactly one payment.succeeded call was received.' },
    ],
  }),
  testCase({
    id: 'tc-91',
    key: 'TC-91',
    projectId: 'p-pay',
    suite: 'Webhooks',
    title: 'Webhook signature can be verified with the endpoint secret',
    priority: 'high',
    taskId: null,
    steps: [
      { action: 'Trigger a test webhook and verify its Signature header with the endpoint secret.', expected: 'The signature is valid.' },
      { action: 'Change one byte of the body and verify again.', expected: 'The signature check fails.' },
    ],
  }),
  testCase({
    id: 'tc-92',
    key: 'TC-92',
    projectId: 'p-pay',
    suite: 'Webhooks',
    title: 'Failed webhook deliveries back off exponentially',
    priority: 'medium',
    taskId: 't-p57',
    steps: [
      { action: 'Make the merchant endpoint return 500 for every request.', expected: 'Retries arrive after about 1, 2, 4 and 8 minutes.' },
      { action: 'Make the endpoint return 200.', expected: 'The next retry succeeds and no more retries are sent.' },
    ],
  }),
]
