-- Demo: two former team members, to show the 30-day removal policy on the Team page.
-- Leo left 45 days ago (eligible for removal); Mia left 12 days ago (removable in 18 days).
-- Neither can sign in (no password). Fictional people.

INSERT INTO users (id, name, initials, email, title, avatar_color, role, active, deactivated_at, deleted_at, password_hash, password_changed_at) VALUES
  ('u-7', 'Leo Park', 'LP', 'leo.park@devflow.example', 'Contract Developer', '#0070b8', 'member', FALSE, UTC_TIMESTAMP(3) - INTERVAL 45 DAY, NULL, NULL, NULL),
  ('u-8', 'Mia Santos', 'MS', 'mia.santos@devflow.example', 'QA Intern', '#00706a', 'viewer', FALSE, UTC_TIMESTAMP(3) - INTERVAL 12 DAY, NULL, NULL, NULL);

INSERT INTO audit_log (id, actor_id, action, target_type, target_id, summary, created_at) VALUES
  ('au-demo-1', 'u-5', 'account.created', 'user', 'u-7', 'Added Leo Park as member', UTC_TIMESTAMP(3) - INTERVAL 200 DAY),
  ('au-demo-2', 'u-5', 'account.deactivated', 'user', 'u-7', 'Deactivated Leo Park', UTC_TIMESTAMP(3) - INTERVAL 45 DAY),
  ('au-demo-3', 'u-5', 'account.created', 'user', 'u-8', 'Added Mia Santos as viewer', UTC_TIMESTAMP(3) - INTERVAL 90 DAY),
  ('au-demo-4', 'u-5', 'account.deactivated', 'user', 'u-8', 'Deactivated Mia Santos', UTC_TIMESTAMP(3) - INTERVAL 12 DAY);
