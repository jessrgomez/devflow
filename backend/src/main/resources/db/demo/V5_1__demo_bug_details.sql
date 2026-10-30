-- Demo: reproduction details for the demo bugs, and one bug at each interesting point of the workflow.
-- WEB-131 has been triaged; PAY-63 (ready for QA) and WEB-127 (closed) keep what V5 gave them.

UPDATE bug_details SET
  steps_to_reproduce = '1. Open Billing > Payment methods\n2. Click the billing date field\n3. Click the next-month arrow',
  expected_result = 'The calendar shows the next month.',
  actual_result = 'The picker closes and no date is selected.',
  environment = 'production',
  browser_device = 'Safari 18 on macOS 15'
WHERE task_id = 't-145';

UPDATE bug_details SET
  status = 'triaged',
  steps_to_reproduce = '1. Open Billing > Payment methods on a 360px-wide screen\n2. Look at a saved card',
  expected_result = 'The expiry date wraps under the card number.',
  actual_result = 'The card number and expiry date overlap.',
  environment = 'staging',
  browser_device = 'Chrome on Android 15 (360px emulator)'
WHERE task_id = 't-131';

UPDATE bug_details SET
  steps_to_reproduce = '1. Open Billing > Address\n2. Type a postal code, then start typing the street',
  expected_result = 'Each suggestion appears once.',
  actual_result = 'Every suggestion appears twice.',
  environment = 'production',
  browser_device = 'Firefox 132 on Windows 11'
WHERE task_id = 't-147';

UPDATE bug_details SET
  steps_to_reproduce = '1. Create a payment with a gateway that answers after 31 seconds\n2. Watch the webhook log',
  expected_result = 'The merchant receives one webhook call.',
  actual_result = 'The merchant receives two webhook calls for the same payment.',
  environment = 'staging'
WHERE task_id = 't-p61';

UPDATE bug_details SET
  steps_to_reproduce = '1. Refund one third of a 10.00 EUR payment\n2. Refund the rest of the payment',
  expected_result = 'The refunds total exactly 10.00 EUR.',
  actual_result = 'The second refund is 6.66 EUR, so only 9.99 EUR is refunded.',
  environment = 'staging'
WHERE task_id = 't-p63';

INSERT INTO bug_events (id, task_id, actor_id, type, from_status, to_status, summary, note, created_at) VALUES
  ('be-demo-1', 't-131', 'u-4', 'transition', 'open', 'triaged', 'triaged the bug', 'Affects every Android user on small phones; fix this sprint.', UTC_TIMESTAMP(3) - INTERVAL 100000 SECOND),
  ('be-demo-2', 't-p63', 'u-3', 'transition', 'in_progress', 'ready_for_qa', 'marked the fix ready for QA', 'Refunds now round the last part up so the total matches the payment.', UTC_TIMESTAMP(3) - INTERVAL 10800 SECOND);
