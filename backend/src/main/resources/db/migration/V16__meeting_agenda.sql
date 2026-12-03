-- Meeting agenda: the topics of a meeting, in order, each with a title, optional details and
-- optional minutes. Additive: a new table only; meetings without items have no agenda.
--
-- meeting_agenda_items   saved with its meeting as one list (like test_case_steps): position is
--                        0..n-1 in the order shown, the primary key keeps two items off the same
--                        position, and the rows go when their meeting does. meetings.agenda (free
--                        text) stays as it is: the form now calls it the meeting's "Description".

CREATE TABLE meeting_agenda_items (
  meeting_id        VARCHAR(40)   NOT NULL,
  position          INT           NOT NULL,
  title             VARCHAR(120)  NOT NULL,
  description       VARCHAR(1000) NOT NULL DEFAULT '',
  -- Optional: how long the item is expected to take, 1 to 480 minutes.
  duration_minutes  INT           NULL,
  PRIMARY KEY (meeting_id, position),
  CONSTRAINT fk_meeting_agenda_items_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id) ON DELETE CASCADE,
  CONSTRAINT chk_meeting_agenda_items_position CHECK (position >= 0),
  CONSTRAINT chk_meeting_agenda_items_duration CHECK (duration_minutes IS NULL OR duration_minutes BETWEEN 1 AND 480)
);
