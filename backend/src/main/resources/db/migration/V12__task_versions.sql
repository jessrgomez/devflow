-- Optimistic concurrency for tasks (groundwork for the Android app, which edits tasks offline).
-- Every saved change to a task adds one. A client that sends If-Match with the version it edited
-- gets 409 when someone else saved in between, instead of overwriting their change.
-- Additive: existing tasks start at 0, and the web app (which sends no If-Match) works as before.

ALTER TABLE tasks ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
