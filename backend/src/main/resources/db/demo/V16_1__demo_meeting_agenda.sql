-- Demo data: agendas. Customer Portal's sprint review prep has four items (55 of its 45 minutes, so
-- the form's "longer than the meeting" note shows too); the payments sync has two; the daily
-- standup has none (its empty state).

INSERT INTO meeting_agenda_items (meeting_id, position, title, description, duration_minutes) VALUES
  ('mtg-web-review', 0, 'Review the previous sprint', 'What shipped in 2.13 and what slipped.', 10),
  ('mtg-web-review', 1, 'Discuss pending tasks', 'Invoice history, checkout regression pass.', 15),
  ('mtg-web-review', 2, 'Assign development tasks', '', 20),
  ('mtg-web-review', 3, 'Review blockers', 'Safari saved-card flow (TC-311).', 10),
  ('mtg-pay-sync', 0, 'Refund queue', 'Anything older than two days.', NULL),
  ('mtg-pay-sync', 1, 'On-call handover', '', 5);
