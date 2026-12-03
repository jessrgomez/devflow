-- Demo data: call links and meetings. Customer Portal meets on Google Meet, Payments API on Zoom;
-- Field Service App has no call link yet (its pages offer to add one). The meetings repeat from
-- November 2026, so they always have occurrences coming up.

UPDATE projects SET meeting_url = 'https://meet.google.com/abc-defg-hij' WHERE id = 'p-web';
UPDATE projects SET meeting_url = 'https://zoom.us/j/5551234567' WHERE id = 'p-pay';

INSERT INTO meetings (id, project_id, title, agenda, starts_at, time_zone, duration_minutes, repeat_rule, all_members,
                      url, created_by, created_at, updated_at) VALUES
  -- 9:30 in Manila, Monday to Friday, from Monday 2 November 2026.
  ('mtg-web-standup', 'p-web', 'Daily standup', 'Yesterday, today, blockers.', '2026-11-02 01:30:00.000',
   'Asia/Manila', 15, 'weekdays', TRUE, NULL, 'u-4', '2026-10-30 08:00:00.000', '2026-10-30 08:00:00.000'),
  -- Thursdays at 14:00 in Berlin, for three people, on its own Meet link.
  ('mtg-web-review', 'p-web', 'Sprint review prep', 'Walk through what ships in 2.14 and what moves.',
   '2026-11-05 13:00:00.000', 'Europe/Berlin', 45, 'weekly', FALSE, 'https://meet.google.com/xyz-review-abc', 'u-4',
   '2026-10-30 08:05:00.000', '2026-10-30 08:05:00.000'),
  -- Payments API: Mondays at 10:00 in Manila.
  ('mtg-pay-sync', 'p-pay', 'Payments weekly sync', 'Refund queue, webhook retries, on-call handover.',
   '2026-11-02 02:00:00.000', 'Asia/Manila', 30, 'weekly', TRUE, NULL, 'u-5', '2026-10-30 09:00:00.000',
   '2026-10-30 09:00:00.000');

INSERT INTO meeting_attendees (meeting_id, position, user_id) VALUES
  ('mtg-web-review', 0, 'u-4'),
  ('mtg-web-review', 1, 'u-1'),
  ('mtg-web-review', 2, 'u-2');
