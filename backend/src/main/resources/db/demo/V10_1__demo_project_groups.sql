-- Demo data: each demo project's #general is its project group (as the backfill would make it).
UPDATE channels SET is_project_group = TRUE WHERE id IN ('c-web-general', 'c-pay-general', 'c-fld-general');
