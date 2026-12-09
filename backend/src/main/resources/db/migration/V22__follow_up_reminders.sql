-- Follow-up reminders: the day before a meeting follow-up is due ("due tomorrow") and the day after it
-- passed ("overdue"), around 9:00 in the meeting's time zone, DevFlow reminds whoever owns it (and,
-- when overdue, the meeting's organizer). Follow-ups: the action items of published minutes and the
-- open blockers of Daily Standups. Additive: one new table, one new column.
--
-- follow_up_reminders              one row per reminder sent, written before the notifications go out:
--                                  only the run that writes it sends them, so each is sent once even
--                                  with several servers. kind: action_item or blocker; stage: due_soon
--                                  or overdue; due_date: the date it was for (a follow-up moved to
--                                  another date is reminded about again). No foreign key: the row
--                                  only says it was sent.
-- notifications.subject_minutes_date  the minutes a notification opens (with subject_meeting_id): an
--                                  action item's reminder opens its minutes.

CREATE TABLE follow_up_reminders (
  kind      VARCHAR(12)  NOT NULL,
  item_id   VARCHAR(40)  NOT NULL,
  stage     VARCHAR(10)  NOT NULL,
  due_date  DATE         NOT NULL,
  sent_at   DATETIME(3)  NOT NULL,
  PRIMARY KEY (kind, item_id, stage, due_date),
  CONSTRAINT chk_follow_up_reminders_kind CHECK (kind IN ('action_item', 'blocker')),
  CONSTRAINT chk_follow_up_reminders_stage CHECK (stage IN ('due_soon', 'overdue'))
);

ALTER TABLE notifications ADD COLUMN subject_minutes_date DATE NULL;
