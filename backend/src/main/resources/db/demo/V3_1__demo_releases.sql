-- Demo releases, deployments and Git links (Phase 9). Fits the existing demo story:
-- v2.13.0 went to staging a few hours ago (see #general and the activity feed) and isn't ready yet.
-- The repositories belong to a fictional GitHub organization; the links lead nowhere.

INSERT INTO releases (id, project_id, version, name, description, target_date, status, released_at, released_by_id, created_by_id, created_at, updated_at) VALUES
  ('rel-web-2-12', 'p-web', '2.12.0', 'Sign-in polish', 'Accessibility and password reset fixes.', CURRENT_DATE - INTERVAL 10 DAY, 'released', UTC_TIMESTAMP(3) - INTERVAL 864000 SECOND, 'u-5', 'u-4', UTC_TIMESTAMP(3) - INTERVAL 2592000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 864000 SECOND),
  ('rel-web-2-13', 'p-web', '2.13.0', 'Saved cards', 'Saved payment cards, paginated invoices and account settings validation.', CURRENT_DATE + INTERVAL 2 DAY, 'planned', NULL, NULL, 'u-4', UTC_TIMESTAMP(3) - INTERVAL 1209600 SECOND, UTC_TIMESTAMP(3) - INTERVAL 16200 SECOND),
  ('rel-web-2-14', 'p-web', '2.14.0', 'Invoice history', 'Invoice history table, PDF downloads and notification preferences.', CURRENT_DATE + INTERVAL 16 DAY, 'planned', NULL, NULL, 'u-4', UTC_TIMESTAMP(3) - INTERVAL 432000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 432000 SECOND),
  ('rel-pay-1-8-1', 'p-pay', '1.8.1', '', 'Webhook retry fixes.', CURRENT_DATE - INTERVAL 20 DAY, 'released', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND, 'u-5', 'u-5', UTC_TIMESTAMP(3) - INTERVAL 2592000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('rel-pay-1-8-2', 'p-pay', '1.8.2', '', 'Refund idempotency keys.', CURRENT_DATE + INTERVAL 5 DAY, 'planned', NULL, NULL, 'u-5', UTC_TIMESTAMP(3) - INTERVAL 604800 SECOND, UTC_TIMESTAMP(3) - INTERVAL 93600 SECOND);

UPDATE tasks SET release_id = 'rel-web-2-12' WHERE id IN ('t-127', 't-129');
UPDATE tasks SET release_id = 'rel-web-2-13' WHERE id IN ('t-131', 't-133', 't-136', 't-138', 't-140', 't-144', 't-147');
UPDATE tasks SET release_id = 'rel-web-2-14' WHERE id IN ('t-142', 't-145', 't-149', 't-150', 't-152');

INSERT INTO deployments (id, release_id, project_id, environment, status, source, commit_sha, url, notes, deployed_by_id, deployed_at) VALUES
  ('dep-web-1', 'rel-web-2-12', 'p-web', 'staging', 'succeeded', 'ci', '4f1c2e9a7b3d5e6f8a9b0c1d2e3f4a5b6c7d8e9f', 'https://staging.portal.devflow.example', '', NULL, UTC_TIMESTAMP(3) - INTERVAL 1036800 SECOND),
  ('dep-web-2', 'rel-web-2-12', 'p-web', 'production', 'succeeded', 'manual', '4f1c2e9a7b3d5e6f8a9b0c1d2e3f4a5b6c7d8e9f', 'https://portal.devflow.example', 'Smoke test passed.', 'u-5', UTC_TIMESTAMP(3) - INTERVAL 864000 SECOND),
  ('dep-web-3', 'rel-web-2-13', 'p-web', 'staging', 'failed', 'ci', '9a8b7c6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0b', NULL, 'Migration timed out.', NULL, UTC_TIMESTAMP(3) - INTERVAL 21600 SECOND),
  ('dep-web-4', 'rel-web-2-13', 'p-web', 'staging', 'succeeded', 'ci', 'b3c4d5e6f7a8b9c0d1e2f3a4b5c6d7e8f9a0b1c2', 'https://staging.portal.devflow.example', '', NULL, UTC_TIMESTAMP(3) - INTERVAL 16200 SECOND),
  ('dep-pay-1', 'rel-pay-1-8-1', 'p-pay', 'production', 'succeeded', 'manual', NULL, NULL, '', 'u-5', UTC_TIMESTAMP(3) - INTERVAL 1728000 SECOND),
  ('dep-pay-2', 'rel-pay-1-8-2', 'p-pay', 'staging', 'succeeded', 'ci', 'c0ffee1234567890abcdef1234567890abcdef12', NULL, '', NULL, UTC_TIMESTAMP(3) - INTERVAL 93600 SECOND);

INSERT INTO git_links (id, task_id, project_id, kind, repository, external_id, title, url, author, state, created_at, updated_at) VALUES
  ('gl-1', 't-142', 'p-web', 'pull_request', 'devflow-demo/customer-portal', '412', 'WEB-142 Responsive invoice history table', 'https://github.com/devflow-demo/customer-portal/pull/412', 'alex-rivera', 'open', UTC_TIMESTAMP(3) - INTERVAL 7200 SECOND, UTC_TIMESTAMP(3) - INTERVAL 3600 SECOND),
  ('gl-2', 't-142', 'p-web', 'commit', 'devflow-demo/customer-portal', '1d2e3f4a5b6c7d8e9f0a1b2c3d4e5f6a7b8c9d0e', 'WEB-142 sortable columns for the invoice table', 'https://github.com/devflow-demo/customer-portal/commit/1d2e3f4a5b6c7d8e9f0a1b2c3d4e5f6a7b8c9d0e', 'alex-rivera', NULL, UTC_TIMESTAMP(3) - INTERVAL 3600 SECOND, UTC_TIMESTAMP(3) - INTERVAL 3600 SECOND),
  ('gl-3', 't-133', 'p-web', 'pull_request', 'devflow-demo/customer-portal', '398', 'Paginated invoices endpoint (WEB-133)', 'https://github.com/devflow-demo/customer-portal/pull/398', 'marcus-chen', 'merged', UTC_TIMESTAMP(3) - INTERVAL 172800 SECOND, UTC_TIMESTAMP(3) - INTERVAL 86400 SECOND),
  ('gl-4', 't-138', 'p-web', 'pull_request', 'devflow-demo/customer-portal', '405', 'WEB-138 inline validation for account settings', 'https://github.com/devflow-demo/customer-portal/pull/405', 'alex-rivera', 'open', UTC_TIMESTAMP(3) - INTERVAL 86400 SECOND, UTC_TIMESTAMP(3) - INTERVAL 43200 SECOND),
  ('gl-5', 't-147', 'p-web', 'commit', 'devflow-demo/customer-portal', '7e6d5c4b3a291807f6e5d4c3b2a1908f7e6d5c4b', 'Dedupe address suggestions, refs WEB-147', 'https://github.com/devflow-demo/customer-portal/commit/7e6d5c4b3a291807f6e5d4c3b2a1908f7e6d5c4b', 'marcus-chen', NULL, UTC_TIMESTAMP(3) - INTERVAL 14400 SECOND, UTC_TIMESTAMP(3) - INTERVAL 14400 SECOND),
  ('gl-6', 't-127', 'p-web', 'pull_request', 'devflow-demo/customer-portal', '377', 'Fix WEB-127 reset link expiry', 'https://github.com/devflow-demo/customer-portal/pull/377', 'marcus-chen', 'merged', UTC_TIMESTAMP(3) - INTERVAL 1296000 SECOND, UTC_TIMESTAMP(3) - INTERVAL 1123200 SECOND);
