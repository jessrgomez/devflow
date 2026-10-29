-- Demo data: the same people, projects, tasks, test runs, chat and notifications
-- as the frontend's mock data (src/mocks), so the UI looks the same on the API.
-- Loaded only with the "demo" profile (on by default). Times are relative to when
-- the migration runs, so a fresh database looks current.
-- All people and email addresses are fictional.

INSERT INTO users (id, name, initials, email, title, avatar_color) VALUES
  ('u-1', 'Alex Rivera', 'AR', 'alex.rivera@devflow.example', 'Frontend Developer', '#0070b8'),
  ('u-2', 'Priya Natarajan', 'PN', 'priya.natarajan@devflow.example', 'QA Engineer', '#00706a'),
  ('u-3', 'Marcus Chen', 'MC', 'marcus.chen@devflow.example', 'Backend Developer', '#b54708'),
  ('u-4', 'Sofia Alvarez', 'SA', 'sofia.alvarez@devflow.example', 'Product Manager', '#6e4bd8'),
  ('u-5', 'Daniel Okafor', 'DO', 'daniel.okafor@devflow.example', 'Tech Lead', '#344054'),
  ('u-6', 'Hana Kim', 'HK', 'hana.kim@devflow.example', 'UI/UX Designer', '#c11574');

INSERT INTO projects (id, project_key, name, description, color) VALUES
  ('p-web', 'WEB', 'Customer Portal', 'Self-service portal for accounts, invoices and payments.', '#0070b8'),
  ('p-pay', 'PAY', 'Payments API', 'Payment, refund and webhook services used by every client app.', '#00706a'),
  ('p-fld', 'FLD', 'Field Service App', 'New mobile app for on-site technicians. Kick-off is next week.', '#6e4bd8');

INSERT INTO project_members (project_id, position, user_id) VALUES
  ('p-web', 0, 'u-1'),
  ('p-web', 1, 'u-2'),
  ('p-web', 2, 'u-3'),
  ('p-web', 3, 'u-4'),
  ('p-web', 4, 'u-5'),
  ('p-web', 5, 'u-6'),
  ('p-pay', 0, 'u-1'),
  ('p-pay', 1, 'u-2'),
  ('p-pay', 2, 'u-3'),
  ('p-pay', 3, 'u-5'),
  ('p-fld', 0, 'u-1'),
  ('p-fld', 1, 'u-4'),
  ('p-fld', 2, 'u-6');

INSERT INTO sprints (id, project_id, name, goal, start_date, end_date) VALUES
  ('s-web-14', 'p-web', 'Sprint 14', 'Ship invoice history and stabilize checkout', CURRENT_DATE - INTERVAL 6 DAY, CURRENT_DATE + INTERVAL 7 DAY),
  ('s-pay-6', 'p-pay', 'Sprint 6', 'Harden refunds and webhook reliability', CURRENT_DATE - INTERVAL 3 DAY, CURRENT_DATE + INTERVAL 10 DAY);

-- The demo tasks have no reporter or creation time of their own; created_at is set to updated_at.
INSERT INTO tasks (id, project_id, task_number, task_key, sprint_id, title, description, type, status, priority, assignee_id, due_date, story_points, reporter_id, created_at, updated_at) VALUES
  ('t-142', 'p-web', 142, 'WEB-142', 's-web-14', 'Build responsive invoice history table', 'Customers need to see their last 24 months of invoices. Table needs sorting by date and amount, a status column, and a stacked layout under 560px.

Designs: invoice-history-v3 in the design file.', 'story', 'in_progress', 'high', 'u-1', CURRENT_DATE + INTERVAL 2 DAY, 5, NULL, UTC_TIMESTAMP(3) - INTERVAL 4200 SECOND, UTC_TIMESTAMP(3) - INTERVAL 4200 SECOND),
  ('t-145', 'p-web', 145, 'WEB-145', 's-web-14', 'Date picker closes on Safari when switching months', 'Steps to reproduce:
1. Open Account settings in Safari 17
2. Click the billing date field
3. Click the next-month arrow

Expected: calendar shows the next month.
Actual: the picker closes and no date is selected.', 'bug', 'todo', 'critical', 'u-1', CURRENT_DATE, 3, NULL, UTC_TIMESTAMP(3) - INTERVAL 10800 SECOND, UTC_TIMESTAMP(3) - INTERVAL 10800 SECOND),
  ('t-138', 'p-web', 138, 'WEB-138', 's-web-14', 'Add inline validation messages to account settings form', '', 'task', 'in_review', 'medium', 'u-1', CURRENT_DATE + INTERVAL 1 DAY, 3, NULL, UTC_TIMESTAMP(3) - INTERVAL 18000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 18000 SECOND),
  ('t-131', 'p-web', 131, 'WEB-131', 's-web-14', 'Payment method cards overflow on screens under 360px', 'Card number and expiry overlap on small Android phones (tested on a 360px-wide emulator). Wrap the expiry under the number below 360px.', 'bug', 'todo', 'high', 'u-1', CURRENT_DATE - INTERVAL 1 DAY, 2, NULL, UTC_TIMESTAMP(3) - INTERVAL 108000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 108000 SECOND),
  ('t-150', 'p-web', 150, 'WEB-150', 's-web-14', 'Session timeout warning modal', '', 'story', 'todo', 'medium', 'u-1', CURRENT_DATE + INTERVAL 9 DAY, 5, NULL, UTC_TIMESTAMP(3) - INTERVAL 93600 SECOND, UTC_TIMESTAMP(3) - INTERVAL 93600 SECOND),
  ('t-133', 'p-web', 133, 'WEB-133', 's-web-14', 'Connect invoice list to paginated invoices endpoint', '', 'task', 'qa', 'high', 'u-3', CURRENT_DATE + INTERVAL 1 DAY, 5, NULL, UTC_TIMESTAMP(3) - INTERVAL 7200 SECOND, UTC_TIMESTAMP(3) - INTERVAL 7200 SECOND),
  ('t-147', 'p-web', 147, 'WEB-147', 's-web-14', 'Billing address autocomplete returns duplicate entries', 'The address lookup returns each suggestion twice when the postal code is typed before the street. Likely two requests resolving out of order.', 'bug', 'in_progress', 'high', 'u-3', CURRENT_DATE + INTERVAL 3 DAY, 3, NULL, UTC_TIMESTAMP(3) - INTERVAL 2700 SECOND, UTC_TIMESTAMP(3) - INTERVAL 2700 SECOND),
  ('t-136', 'p-web', 136, 'WEB-136', 's-web-14', 'Regression test pass for the checkout flow', '', 'task', 'qa', 'medium', 'u-2', CURRENT_DATE + INTERVAL 2 DAY, 5, NULL, UTC_TIMESTAMP(3) - INTERVAL 14400 SECOND, UTC_TIMESTAMP(3) - INTERVAL 14400 SECOND),
  ('t-149', 'p-web', 149, 'WEB-149', 's-web-14', 'Notification preferences screen', '', 'story', 'in_progress', 'low', 'u-5', CURRENT_DATE + INTERVAL 5 DAY, 3, NULL, UTC_TIMESTAMP(3) - INTERVAL 28800 SECOND, UTC_TIMESTAMP(3) - INTERVAL 28800 SECOND),
  ('t-144', 'p-web', 144, 'WEB-144', 's-web-14', 'Upgrade charting library and drop unused locales', '', 'task', 'in_review', 'low', 'u-5', CURRENT_DATE + INTERVAL 4 DAY, 2, NULL, UTC_TIMESTAMP(3) - INTERVAL 36000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 36000 SECOND),
  ('t-129', 'p-web', 129, 'WEB-129', 's-web-14', 'Accessibility fixes for the sign-in page', '', 'task', 'done', 'medium', 'u-6', CURRENT_DATE - INTERVAL 2 DAY, 3, NULL, UTC_TIMESTAMP(3) - INTERVAL 72000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 72000 SECOND),
  ('t-140', 'p-web', 140, 'WEB-140', 's-web-14', 'Header redesign handoff to development', '', 'story', 'done', 'low', 'u-6', CURRENT_DATE - INTERVAL 3 DAY, 2, NULL, UTC_TIMESTAMP(3) - INTERVAL 180000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 180000 SECOND),
  ('t-127', 'p-web', 127, 'WEB-127', 's-web-14', 'Password reset link expires before the stated 24 hours', '', 'bug', 'done', 'critical', 'u-3', CURRENT_DATE - INTERVAL 4 DAY, 2, NULL, UTC_TIMESTAMP(3) - INTERVAL 259200 SECOND, UTC_TIMESTAMP(3) - INTERVAL 259200 SECOND),
  ('t-152', 'p-web', 152, 'WEB-152', NULL, 'Download invoice as PDF', '', 'story', 'todo', 'medium', NULL, NULL, 8, NULL, UTC_TIMESTAMP(3) - INTERVAL 21600 SECOND, UTC_TIMESTAMP(3) - INTERVAL 21600 SECOND),
  ('t-p58', 'p-pay', 58, 'PAY-58', 's-pay-6', 'Idempotency keys for the refund endpoint', 'Accept an Idempotency-Key header on POST /refunds and return the stored response for repeats within 24 hours.', 'story', 'in_progress', 'high', 'u-3', CURRENT_DATE + INTERVAL 2 DAY, 5, NULL, UTC_TIMESTAMP(3) - INTERVAL 7200 SECOND, UTC_TIMESTAMP(3) - INTERVAL 7200 SECOND),
  ('t-p61', 'p-pay', 61, 'PAY-61', 's-pay-6', 'Webhook retries fire twice after a gateway timeout', 'When the gateway times out after 30s we retry, but the original request sometimes succeeds too, so merchants get two webhook calls. Needs an idempotency check on delivery.', 'bug', 'in_review', 'critical', 'u-3', CURRENT_DATE, 3, NULL, UTC_TIMESTAMP(3) - INTERVAL 3300 SECOND, UTC_TIMESTAMP(3) - INTERVAL 3300 SECOND),
  ('t-p63', 'p-pay', 63, 'PAY-63', 's-pay-6', 'Currency rounding mismatch on partial refunds', '', 'bug', 'qa', 'high', 'u-3', CURRENT_DATE + INTERVAL 1 DAY, 3, NULL, UTC_TIMESTAMP(3) - INTERVAL 10800 SECOND, UTC_TIMESTAMP(3) - INTERVAL 10800 SECOND),
  ('t-p55', 'p-pay', 55, 'PAY-55', 's-pay-6', 'Document error codes in the OpenAPI spec', '', 'task', 'todo', 'medium', 'u-1', CURRENT_DATE + INTERVAL 4 DAY, 2, NULL, UTC_TIMESTAMP(3) - INTERVAL 86400 SECOND, UTC_TIMESTAMP(3) - INTERVAL 86400 SECOND),
  ('t-p60', 'p-pay', 60, 'PAY-60', 's-pay-6', 'Status filter for the admin refunds list', '', 'task', 'todo', 'low', 'u-1', CURRENT_DATE + INTERVAL 9 DAY, 3, NULL, UTC_TIMESTAMP(3) - INTERVAL 144000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 144000 SECOND),
  ('t-p57', 'p-pay', 57, 'PAY-57', 's-pay-6', 'Contract tests against the payment provider sandbox', '', 'task', 'in_progress', 'medium', 'u-2', CURRENT_DATE + INTERVAL 3 DAY, 5, NULL, UTC_TIMESTAMP(3) - INTERVAL 21600 SECOND, UTC_TIMESTAMP(3) - INTERVAL 21600 SECOND),
  ('t-p52', 'p-pay', 52, 'PAY-52', 's-pay-6', 'Rate limiting for public endpoints', '', 'story', 'done', 'medium', 'u-5', CURRENT_DATE - INTERVAL 2 DAY, 5, NULL, UTC_TIMESTAMP(3) - INTERVAL 172800 SECOND, UTC_TIMESTAMP(3) - INTERVAL 172800 SECOND);

INSERT INTO test_cases (id, project_id, case_number, case_key, suite, title, priority, task_id, preconditions, created_by_id, created_at, updated_at) VALUES
  ('tc-301', 'p-web', 301, 'TC-301', 'Checkout', 'Guest checkout with a new card', 'critical', 't-136', 'Signed out. Cart contains at least one item.', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-302', 'p-web', 302, 'TC-302', 'Checkout', 'Apply a promo code at checkout', 'medium', 't-136', '', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-305', 'p-web', 305, 'TC-305', 'Checkout', 'Billing address autocomplete suggests each address once', 'high', 't-136', '', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-311', 'p-web', 311, 'TC-311', 'Checkout', 'Pay with a saved card', 'critical', 't-136', 'Signed in as a customer with a saved Visa card. Run on Chrome and Safari.', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-312', 'p-web', 312, 'TC-312', 'Checkout', 'Declined card shows a clear error', 'high', 't-136', '', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-320', 'p-web', 320, 'TC-320', 'Invoices', 'Invoice list loads the first page of 20 invoices', 'high', 't-133', 'Customer account with at least 45 invoices.', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 172800 SECOND, UTC_TIMESTAMP(3) - INTERVAL 172800 SECOND),
  ('tc-321', 'p-web', 321, 'TC-321', 'Invoices', 'Load more invoices', 'medium', 't-133', 'Customer account with at least 45 invoices.', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 172800 SECOND, UTC_TIMESTAMP(3) - INTERVAL 172800 SECOND),
  ('tc-322', 'p-web', 322, 'TC-322', 'Invoices', 'Invoice history table stacks on small screens', 'medium', 't-142', '', 'u-1', UTC_TIMESTAMP(3) - INTERVAL 86400 SECOND, UTC_TIMESTAMP(3) - INTERVAL 86400 SECOND),
  ('tc-330', 'p-web', 330, 'TC-330', 'Account settings', 'Inline error for an invalid phone number', 'medium', 't-138', '', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-331', 'p-web', 331, 'TC-331', 'Account settings', 'Change the billing date with the date picker', 'high', NULL, 'Run on Safari 17 and Chrome.', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-340', 'p-web', 340, 'TC-340', 'Sign-in', 'Sign in using only the keyboard', 'high', 't-129', '', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-341', 'p-web', 341, 'TC-341', 'Sign-in', 'Password reset link works for 24 hours', 'high', NULL, 'Test account with access to its mailbox. The clock override is enabled on staging.', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-342', 'p-web', 342, 'TC-342', 'Sign-in', 'Screen reader announces sign-in errors', 'medium', 't-129', '', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-81', 'p-pay', 81, 'TC-81', 'Refunds', 'Full refund returns the whole captured amount', 'critical', NULL, 'A captured payment of 49.90 EUR in the sandbox.', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-82', 'p-pay', 82, 'TC-82', 'Refunds', 'Repeated refund request with the same Idempotency-Key', 'high', 't-p58', '', 'u-3', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-84', 'p-pay', 84, 'TC-84', 'Refunds', 'Refund above the captured amount is rejected', 'high', NULL, '', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-88', 'p-pay', 88, 'TC-88', 'Refunds', 'Partial refund rounds to the currency’s minor unit', 'high', NULL, '', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-90', 'p-pay', 90, 'TC-90', 'Webhooks', 'Webhook is delivered once after a gateway timeout', 'critical', NULL, 'Merchant webhook endpoint pointed at the request inspector.', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-91', 'p-pay', 91, 'TC-91', 'Webhooks', 'Webhook signature can be verified with the endpoint secret', 'high', NULL, '', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('tc-92', 'p-pay', 92, 'TC-92', 'Webhooks', 'Failed webhook deliveries back off exponentially', 'medium', 't-p57', '', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND);

INSERT INTO test_case_steps (test_case_id, position, action, expected) VALUES
  ('tc-301', 0, 'Open the cart and choose “Check out as guest”.', 'The payment step opens without asking to sign in.'),
  ('tc-301', 1, 'Enter test card 4242 4242 4242 4242, any future expiry and CVC 123.', 'The card is accepted and the Pay button is enabled.'),
  ('tc-301', 2, 'Select Pay now.', 'The confirmation page shows an order number.'),
  ('tc-302', 0, 'Add an item and enter promo code AUTUMN10 in the order summary.', 'A 10% discount line appears and the total updates.'),
  ('tc-302', 1, 'Enter an expired code, SPRING5.', '“This code has expired” is shown and the total doesn’t change.'),
  ('tc-305', 0, 'In the billing address, type postal code 94103 first.', 'Nothing is suggested yet.'),
  ('tc-305', 1, 'Type “Market St” in the street field.', 'Each matching address is suggested exactly once.'),
  ('tc-311', 0, 'Add an item to the cart and open checkout.', 'The saved card is listed under Payment method.'),
  ('tc-311', 1, 'Select the saved card.', 'Only the CVC field is requested.'),
  ('tc-311', 2, 'Enter CVC 123 and select Pay now.', 'The confirmation page shows an order number.'),
  ('tc-312', 0, 'Pay with test card 4000 0000 0000 0002.', '“Your card was declined” is shown next to the card field.'),
  ('tc-312', 1, 'Change the card to 4242 4242 4242 4242 and pay again.', 'The payment succeeds without reloading the page.'),
  ('tc-320', 0, 'Open Billing → Invoices.', 'The 20 newest invoices are shown, newest first.'),
  ('tc-321', 0, 'Scroll to the end of the invoice list and select “Load more”.', 'The next 20 invoices are added below, with no duplicates.'),
  ('tc-321', 1, 'Select “Load more” until the end of the list.', 'The button is replaced by “All invoices loaded”.'),
  ('tc-322', 0, 'Open the invoice history at 375px wide.', 'Each invoice is shown as a stacked card with date, amount and status.'),
  ('tc-322', 1, 'Sort by amount.', 'Cards are reordered from highest to lowest amount.'),
  ('tc-330', 0, 'In Account settings, enter “12ab” as the phone number and leave the field.', '“Enter a valid phone number” appears under the field.'),
  ('tc-330', 1, 'Correct the number and save.', 'The error disappears and “Settings saved” is shown.'),
  ('tc-331', 0, 'Open Account settings and select the billing date field.', 'The calendar opens on the current billing date.'),
  ('tc-331', 1, 'Select the next-month arrow.', 'The calendar shows the next month and stays open.'),
  ('tc-331', 2, 'Pick the 15th and save.', 'The new billing date is shown in the field.'),
  ('tc-340', 0, 'Tab through the sign-in page.', 'Focus moves through email, password, “Remember me”, Sign in and “Forgot password” in that order, always visible.'),
  ('tc-340', 1, 'Enter valid credentials and press Enter.', 'You are signed in and land on the dashboard.'),
  ('tc-341', 0, 'Request a password reset and open the email.', 'The email says the link is valid for 24 hours.'),
  ('tc-341', 1, 'Move the staging clock forward 23 hours and open the link.', 'The “Choose a new password” page opens.'),
  ('tc-341', 2, 'Move the clock forward another 2 hours and open the link again.', '“This link has expired” is shown with a button to request a new one.'),
  ('tc-342', 0, 'With VoiceOver on, submit the form with a wrong password.', '“Email or password is incorrect” is announced once.'),
  ('tc-81', 0, 'POST /refunds with the payment ID and no amount.', '201 Created, refund amount 49.90 EUR, status “pending”.'),
  ('tc-81', 1, 'Wait for the refund.succeeded webhook.', 'The payment status is “refunded”.'),
  ('tc-82', 0, 'POST /refunds with header Idempotency-Key: test-82.', '201 Created with a refund ID.'),
  ('tc-82', 1, 'Repeat the same request within 24 hours.', 'The same response and refund ID are returned; no second refund is created.'),
  ('tc-84', 0, 'POST /refunds for 60.00 EUR on a 49.90 EUR payment.', '422 with error code refund_exceeds_capture.'),
  ('tc-88', 0, 'Refund one third of a 10.00 EUR payment (3.333…).', 'The refund amount is 3.33 EUR.'),
  ('tc-88', 1, 'Refund the rest of the payment.', 'The second refund is 6.67 EUR and the total refunded is exactly 10.00 EUR.'),
  ('tc-88', 2, 'Repeat with a 1000 JPY payment.', 'Amounts are whole yen (333 and 667).'),
  ('tc-90', 0, 'Create a payment with the sandbox flag simulate_timeout=30s.', 'The API returns 202 and retries in the background.'),
  ('tc-90', 1, 'Check the request inspector after 2 minutes.', 'Exactly one payment.succeeded call was received.'),
  ('tc-91', 0, 'Trigger a test webhook and verify its Signature header with the endpoint secret.', 'The signature is valid.'),
  ('tc-91', 1, 'Change one byte of the body and verify again.', 'The signature check fails.'),
  ('tc-92', 0, 'Make the merchant endpoint return 500 for every request.', 'Retries arrive after about 1, 2, 4 and 8 minutes.'),
  ('tc-92', 1, 'Make the endpoint return 200.', 'The next retry succeeds and no more retries are sent.');

-- Oldest first, so a retest is inserted after the result it re-checks.
INSERT INTO test_results (id, test_case_id, project_id, status, notes, bug_task_id, retest_of_result_id, executed_by_id, executed_at) VALUES
  ('r-8', 'tc-340', 'p-web', 'failed', 'Focus skips the “Remember me” checkbox and the focus ring is invisible on the Sign in button.', 't-129', NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 864000 SECOND),
  ('r-10', 'tc-341', 'p-web', 'failed', 'The link expired after about 12 hours: at +13h the page said “This link has expired”.', 't-127', NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 345600 SECOND),
  ('r-9', 'tc-340', 'p-web', 'passed', 'Focus order and focus ring are correct now.', 't-129', 'r-8', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 259200 SECOND),
  ('r-11', 'tc-342', 'p-web', 'passed', '', NULL, NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 259200 SECOND),
  ('r-23', 'tc-90', 'p-pay', 'failed', 'Two payment.succeeded calls arrived 31 seconds apart with the same event ID.', 't-p61', NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 172800 SECOND),
  ('r-7', 'tc-331', 'p-web', 'failed', 'Safari 17: the picker closes as soon as the next-month arrow is selected, so no date can be picked in another month. Chrome is fine.', 't-145', NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 108000 SECOND),
  ('r-22', 'tc-88', 'p-pay', 'failed', 'The second refund was 6.66 EUR, so only 9.99 EUR was refunded in total. JPY is correct.', 't-p63', NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 93600 SECOND),
  ('r-25', 'tc-92', 'p-pay', 'blocked', 'The sandbox can’t make the merchant endpoint return 500 yet. Waiting for PAY-57.', NULL, NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 86400 SECOND),
  ('r-3', 'tc-305', 'p-web', 'failed', 'With the postal code typed first, every address is suggested twice (two “1 Market St” rows). Typing the street first works.', 't-147', NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 72000 SECOND),
  ('r-1', 'tc-301', 'p-web', 'passed', '', NULL, NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 68400 SECOND),
  ('r-2', 'tc-302', 'p-web', 'passed', '', NULL, NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 68400 SECOND),
  ('r-5', 'tc-312', 'p-web', 'passed', '', NULL, NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 68400 SECOND),
  ('r-6', 'tc-330', 'p-web', 'blocked', 'Staging is still on the build before WEB-138, so the new validation isn’t there yet.', NULL, NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 21600 SECOND),
  ('r-20', 'tc-81', 'p-pay', 'passed', '', NULL, NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 18000 SECOND),
  ('r-21', 'tc-84', 'p-pay', 'passed', '', NULL, NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 18000 SECOND),
  ('r-24', 'tc-91', 'p-pay', 'passed', '', NULL, NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 18000 SECOND),
  ('r-4', 'tc-311', 'p-web', 'failed', 'Safari 17: after selecting the saved card and entering the CVC, Pay now stays disabled. Chrome 130 works. Console error attached.', NULL, NULL, 'u-2', UTC_TIMESTAMP(3) - INTERVAL 7200 SECOND);

INSERT INTO evidence (id, result_id, position, type, name, url, content_type, size) VALUES
  ('ev-3', 'r-22', 0, 'file', 'refund-rounding.log', NULL, 'text/plain', 249),
  ('ev-1', 'r-4', 0, 'file', 'saved-card-safari.svg', NULL, 'image/svg+xml', 989),
  ('ev-2', 'r-4', 1, 'file', 'safari-console.log', NULL, 'text/plain', 170);

-- The screenshot is an SVG drawn for the demo. Uploads can't be SVG (it can carry scripts), and
-- the download endpoint serves every file with a sandboxing Content-Security-Policy anyway.
INSERT INTO evidence_files (evidence_id, content) VALUES
  ('ev-3', X'504F5354202F726566756E6473207B227061796D656E74223A227061795F39517832222C22616D6F756E74223A22332E333333227D202D3E20323031207B22616D6F756E74223A22332E3333222C2263757272656E6379223A22455552227D0A504F5354202F726566756E6473207B227061796D656E74223A227061795F39517832227D202D3E20323031207B22616D6F756E74223A22362E3636222C2263757272656E6379223A22455552227D0A474554202F7061796D656E74732F7061795F39517832202D3E20323030207B22616D6F756E745F726566756E646564223A22392E3939222C22616D6F756E74223A2231302E3030227D0A'),
  ('ev-1', X'3C73766720786D6C6E733D22687474703A2F2F7777772E77332E6F72672F323030302F737667222077696474683D2238303022206865696768743D22353030222076696577426F783D223020302038303020353030223E0A20203C726563742077696474683D2238303022206865696768743D22353030222066696C6C3D2223663466366639222F3E0A20203C726563742077696474683D2238303022206865696768743D223430222066696C6C3D2223646465326561222F3E0A20203C636972636C652063783D223234222063793D2232302220723D2236222066696C6C3D2223663937303636222F3E3C636972636C652063783D223434222063793D2232302220723D2236222066696C6C3D2223666462303232222F3E3C636972636C652063783D223634222063793D2232302220723D2236222066696C6C3D2223333264353833222F3E0A20203C7265637420783D2239362220793D223130222077696474683D2235363022206865696768743D223230222072783D223130222066696C6C3D2223666666222F3E0A20203C7265637420783D223136302220793D223936222077696474683D2234383022206865696768743D22333030222072783D223132222066696C6C3D222366666622207374726F6B653D2223646465326561222F3E0A20203C7465787420783D223139322220793D223134382220666F6E742D66616D696C793D2273616E732D73657269662220666F6E742D73697A653D2232322220666F6E742D7765696768743D22363030222066696C6C3D2223313031383238223E5061796D656E743C2F746578743E0A20203C7265637420783D223139322220793D22313736222077696474683D2234313622206865696768743D223536222072783D2238222066696C6C3D2223666465636563222F3E0A20203C7465787420783D223230382220793D223231302220666F6E742D66616D696C793D2273616E732D73657269662220666F6E742D73697A653D223135222066696C6C3D2223623432333138223E506179206E6F772073746179732064697361626C656420616674657220656E746572696E6720746865204356433C2F746578743E0A20203C7265637420783D223139322220793D22333230222077696474683D2234313622206865696768743D223434222072783D2238222066696C6C3D2223393861326233222F3E0A20203C7465787420783D223430302220793D223334382220666F6E742D66616D696C793D2273616E732D73657269662220666F6E742D73697A653D223136222066696C6C3D22236666662220746578742D616E63686F723D226D6964646C65223E506179206E6F773C2F746578743E0A3C2F7376673E'),
  ('ev-2', X'5B4572726F725D20547970654572726F723A20756E646566696E6564206973206E6F7420616E206F626A65637420286576616C756174696E6720277361766564436172642E637663456C656D656E742E6F6E27290A202020206174206D6F756E745361766564436172642028636865636B6F75742E6A733A323132290A2020202061742073656C6563745061796D656E744D6574686F642028636865636B6F75742E6A733A313438290A');

INSERT INTO channels (id, project_id, name, description, created_by_id, created_at) VALUES
  ('c-web-general', 'p-web', 'general', 'Announcements and anything about the Customer Portal.', 'u-5', UTC_TIMESTAMP(3) - INTERVAL 5184000 SECOND),
  ('c-web-frontend', 'p-web', 'frontend', 'UI work, code reviews and design questions.', 'u-1', UTC_TIMESTAMP(3) - INTERVAL 4752000 SECOND),
  ('c-web-qa', 'p-web', 'qa', 'Test runs, failures and retests.', 'u-2', UTC_TIMESTAMP(3) - INTERVAL 3456000 SECOND),
  ('c-pay-general', 'p-pay', 'general', 'Announcements and anything about the Payments API.', 'u-5', UTC_TIMESTAMP(3) - INTERVAL 4320000 SECOND),
  ('c-pay-api-design', 'p-pay', 'api-design', 'Endpoint and contract decisions before they ship.', 'u-3', UTC_TIMESTAMP(3) - INTERVAL 3888000 SECOND),
  ('c-fld-general', 'p-fld', 'general', 'Kick-off planning for the Field Service App.', 'u-4', UTC_TIMESTAMP(3) - INTERVAL 172800 SECOND);

INSERT INTO messages (id, project_id, conversation_type, conversation_id, author_id, body, created_at) VALUES
  ('m-web-gen-1', 'p-web', 'channel', 'c-web-general', 'u-4', 'Sprint 14 goal: ship invoice history and stabilize checkout. The demo is next Thursday.', UTC_TIMESTAMP(3) - INTERVAL 183600 SECOND),
  ('m-pay-gen-1', 'p-pay', 'channel', 'c-pay-general', 'u-5', 'Refund idempotency (PAY-58) is the priority this sprint. Webhook reliability comes right after.', UTC_TIMESTAMP(3) - INTERVAL 100800 SECOND),
  ('m-web-fe-1', 'p-web', 'channel', 'c-web-frontend', 'u-5', 'Reminder: the charting upgrade (WEB-144) drops unused locales, so check any page with charts after rebasing.', UTC_TIMESTAMP(3) - INTERVAL 93600 SECOND),
  ('m-web-142-1', 'p-web', 'ticket', 't-142', 'u-6', 'Sorting by amount should keep failed payments at the top. Is that doable?', UTC_TIMESTAMP(3) - INTERVAL 90000 SECOND),
  ('m-web-142-2', 'p-web', 'ticket', 't-142', 'u-1', 'Yes, I’ll add a secondary sort on status.', UTC_TIMESTAMP(3) - INTERVAL 86400 SECOND),
  ('m-web-qa-1', 'p-web', 'channel', 'c-web-qa', 'u-2', 'Checkout regression pass started. Results are going into the QA Center as I go.', UTC_TIMESTAMP(3) - INTERVAL 72000 SECOND),
  ('m-pay-api-1', 'p-pay', 'channel', 'c-pay-api-design', 'u-3', 'Proposal: retries reuse the same Idempotency-Key and get the stored response back. Thoughts?', UTC_TIMESTAMP(3) - INTERVAL 21600 SECOND),
  ('m-web-136-1', 'p-web', 'ticket', 't-136', 'u-3', 'Checkout API changes for saved cards are deployed to staging, ready for the regression pass.', UTC_TIMESTAMP(3) - INTERVAL 18000 SECOND),
  ('m-pay-api-2', 'p-pay', 'channel', 'c-pay-api-design', 'u-5', 'Agreed. @Alex Rivera can you add the new error codes to the spec as part of PAY-55?', UTC_TIMESTAMP(3) - INTERVAL 18000 SECOND),
  ('m-web-gen-2', 'p-web', 'channel', 'c-web-general', 'u-5', 'v2.13.0 is on staging. Please smoke-test checkout before Friday.', UTC_TIMESTAMP(3) - INTERVAL 16200 SECOND),
  ('m-web-gen-3', 'p-web', 'channel', 'c-web-general', 'u-6', 'Updated invoice history designs are in the design file. @Alex Rivera the stacked layout under 560px changed slightly, see WEB-142.', UTC_TIMESTAMP(3) - INTERVAL 12600 SECOND),
  ('m-web-fe-2', 'p-web', 'channel', 'c-web-frontend', 'u-1', 'Sticky header for the invoice table is pushed. WEB-142 is close.', UTC_TIMESTAMP(3) - INTERVAL 10800 SECOND),
  ('m-web-fe-3', 'p-web', 'channel', 'c-web-frontend', 'u-5', 'Nice. Can someone also look at the date picker in Safari? WEB-145 is critical.', UTC_TIMESTAMP(3) - INTERVAL 10080 SECOND),
  ('m-web-fe-4', 'p-web', 'channel', 'c-web-frontend', 'u-1', 'On it after lunch.', UTC_TIMESTAMP(3) - INTERVAL 9720 SECOND),
  ('m-web-qa-2', 'p-web', 'channel', 'c-web-qa', 'u-2', 'TC-311 fails on Safari 17: Pay now stays disabled with a saved card. Checking a few more devices before filing a bug.', UTC_TIMESTAMP(3) - INTERVAL 7200 SECOND),
  ('m-pay-58-1', 'p-pay', 'ticket', 't-p58', 'u-3', 'Keys are stored for 24h. Open question: should retries reuse the same key?', UTC_TIMESTAMP(3) - INTERVAL 7200 SECOND),
  ('m-web-142-3', 'p-web', 'ticket', 't-142', 'u-1', 'Sticky header fix is pushed. Can someone check it on an iPad?', UTC_TIMESTAMP(3) - INTERVAL 4200 SECOND),
  ('m-web-fe-5', 'p-web', 'channel', 'c-web-frontend', 'u-3', 'Heads-up: the invoices endpoint now returns 20 per page with a cursor (WEB-133).', UTC_TIMESTAMP(3) - INTERVAL 3000 SECOND),
  ('m-web-147-1', 'p-web', 'ticket', 't-147', 'u-3', 'Found it: two lookups race when the postal code is typed first. The fix will be in review soon.', UTC_TIMESTAMP(3) - INTERVAL 2400 SECOND),
  ('m-web-136-2', 'p-web', 'ticket', 't-136', 'u-2', '@Alex Rivera can you check the saved-card flow on Safari? TC-311 fails there.', UTC_TIMESTAMP(3) - INTERVAL 1500 SECOND);

INSERT INTO message_mentions (message_id, position, user_id) VALUES
  ('m-pay-api-2', 0, 'u-1'),
  ('m-web-gen-3', 0, 'u-1'),
  ('m-web-136-2', 0, 'u-1');

INSERT INTO read_markers (user_id, conversation_type, conversation_id, last_read_at) VALUES
  ('u-1', 'channel', 'c-web-general', UTC_TIMESTAMP(3) - INTERVAL 86400 SECOND),
  ('u-1', 'channel', 'c-web-frontend', UTC_TIMESTAMP(3) - INTERVAL 9720 SECOND),
  ('u-1', 'channel', 'c-web-qa', UTC_TIMESTAMP(3) - INTERVAL 3600 SECOND),
  ('u-1', 'ticket', 't-142', UTC_TIMESTAMP(3) - INTERVAL 4200 SECOND),
  ('u-1', 'ticket', 't-136', UTC_TIMESTAMP(3) - INTERVAL 14400 SECOND),
  ('u-1', 'channel', 'c-pay-general', UTC_TIMESTAMP(3) - INTERVAL 86400 SECOND),
  ('u-1', 'channel', 'c-pay-api-design', UTC_TIMESTAMP(3) - INTERVAL 14400 SECOND),
  ('u-1', 'ticket', 't-p58', UTC_TIMESTAMP(3) - INTERVAL 3600 SECOND);

INSERT INTO activity (id, project_id, type, actor_id, action, target, detail, excerpt, created_at) VALUES
  ('a-25', 'p-pay', 'assigned', 'u-5', 'assigned', 'PAY-55', 'to Alex Rivera', NULL, UTC_TIMESTAMP(3) - INTERVAL 100800 SECOND),
  ('a-23', 'p-pay', 'test_failed', 'u-2', 'marked', 'TC-88', 'as failed on PAY-63 (partial refund rounding)', NULL, UTC_TIMESTAMP(3) - INTERVAL 93600 SECOND),
  ('a-24', 'p-pay', 'deploy', 'u-5', 'deployed', 'v1.8.2', 'to staging', NULL, UTC_TIMESTAMP(3) - INTERVAL 93600 SECOND),
  ('a-10', 'p-web', 'completed', 'u-6', 'completed', 'WEB-129', NULL, NULL, UTC_TIMESTAMP(3) - INTERVAL 72000 SECOND),
  ('a-9', 'p-web', 'test_passed', 'u-2', 'passed', 'Checkout smoke suite', '(24 of 24 cases)', NULL, UTC_TIMESTAMP(3) - INTERVAL 68400 SECOND),
  ('a-8', 'p-web', 'created', 'u-4', 'created', 'WEB-152', '“Download invoice as PDF”', NULL, UTC_TIMESTAMP(3) - INTERVAL 21600 SECOND),
  ('a-7', 'p-web', 'status_change', 'u-1', 'moved', 'WEB-138', 'to In review', NULL, UTC_TIMESTAMP(3) - INTERVAL 18000 SECOND),
  ('a-6', 'p-web', 'deploy', 'u-5', 'deployed', 'v2.13.0', 'to staging', NULL, UTC_TIMESTAMP(3) - INTERVAL 16200 SECOND),
  ('a-5', 'p-web', 'assigned', 'u-5', 'assigned', 'WEB-145', 'to Alex Rivera', NULL, UTC_TIMESTAMP(3) - INTERVAL 10800 SECOND),
  ('a-4', 'p-web', 'status_change', 'u-3', 'moved', 'WEB-133', 'to In QA', NULL, UTC_TIMESTAMP(3) - INTERVAL 7920 SECOND),
  ('a-3', 'p-web', 'test_failed', 'u-2', 'marked', 'TC-311', 'as failed on WEB-136 (checkout with saved card)', NULL, UTC_TIMESTAMP(3) - INTERVAL 7200 SECOND),
  ('a-22', 'p-pay', 'comment', 'u-3', 'commented on', 'PAY-58', NULL, 'Keys are stored for 24h. Open question: should retries reuse the same key?', UTC_TIMESTAMP(3) - INTERVAL 7200 SECOND),
  ('a-2', 'p-web', 'comment', 'u-1', 'commented on', 'WEB-142', NULL, 'Sticky header fix is pushed. Can someone check it on an iPad?', UTC_TIMESTAMP(3) - INTERVAL 4200 SECOND),
  ('a-21', 'p-pay', 'status_change', 'u-3', 'moved', 'PAY-61', 'to In review', NULL, UTC_TIMESTAMP(3) - INTERVAL 3300 SECOND),
  ('a-1', 'p-web', 'status_change', 'u-3', 'moved', 'WEB-147', 'to In progress', NULL, UTC_TIMESTAMP(3) - INTERVAL 2700 SECOND);

INSERT INTO notifications (id, user_id, type, project_id, actor_id, message, target, excerpt, is_read, created_at, subject_type, subject_conversation_type, subject_conversation_id, subject_channel_name, subject_task_key, subject_message_id, subject_case_key) VALUES
  ('n-7', 'u-1', 'mention', 'p-pay', 'u-5', 'mentioned you in', '#api-design', 'Agreed. @Alex Rivera can you add the new error codes to the spec as part of PAY-55?', TRUE, UTC_TIMESTAMP(3) - INTERVAL 18000 SECOND, 'message', 'channel', 'c-pay-api-design', 'api-design', NULL, 'm-pay-api-2', NULL),
  ('n-5', 'u-1', 'deploy', 'p-web', 'u-5', 'deployed v2.13.0 to staging for', 'Customer Portal', '', TRUE, UTC_TIMESTAMP(3) - INTERVAL 16200 SECOND, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
  ('n-6', 'u-1', 'mention', 'p-web', 'u-6', 'mentioned you in', '#general', 'Updated invoice history designs are in the design file. @Alex Rivera the stacked layout under 560px changed slightly, see WEB-142.', FALSE, UTC_TIMESTAMP(3) - INTERVAL 12600 SECOND, 'message', 'channel', 'c-web-general', 'general', NULL, 'm-web-gen-3', NULL),
  ('n-3', 'u-1', 'assigned', 'p-web', 'u-5', 'assigned you', 'WEB-145', '', FALSE, UTC_TIMESTAMP(3) - INTERVAL 10800 SECOND, 'task', NULL, NULL, NULL, 'WEB-145', NULL, NULL),
  ('n-4', 'u-1', 'test_failed', 'p-web', 'u-2', 'reported a failure in', 'TC-311', '', TRUE, UTC_TIMESTAMP(3) - INTERVAL 7200 SECOND, 'test_case', NULL, NULL, NULL, NULL, NULL, 'TC-311'),
  ('n-2', 'u-1', 'review_requested', 'p-pay', 'u-3', 'requested your review on', 'PAY-61', '', FALSE, UTC_TIMESTAMP(3) - INTERVAL 3300 SECOND, 'task', NULL, NULL, NULL, 'PAY-61', NULL, NULL),
  ('n-1', 'u-1', 'mention', 'p-web', 'u-2', 'mentioned you in the discussion on', 'WEB-136', '@Alex Rivera can you check the saved-card flow on Safari? TC-311 fails there.', FALSE, UTC_TIMESTAMP(3) - INTERVAL 1500 SECOND, 'message', 'ticket', 't-136', NULL, 'WEB-136', 'm-web-136-2', NULL);
