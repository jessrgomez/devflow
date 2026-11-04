-- Demo data: a private channel in the Customer Portal for its Project Manager and Tech Lead.
-- Alex, Marcus, Priya and Hana are on the project but don't see it.
INSERT INTO channels (id, project_id, name, description, is_private, created_by_id, created_at) VALUES
  ('c-web-leads', 'p-web', 'leads', 'Planning and staffing, for the project leads.', TRUE, 'u-4',
   UTC_TIMESTAMP(3) - INTERVAL 2592000 SECOND);

INSERT INTO channel_members (channel_id, user_id) VALUES
  ('c-web-leads', 'u-4'),
  ('c-web-leads', 'u-5');

INSERT INTO messages (id, project_id, conversation_type, conversation_id, author_id, body, created_at) VALUES
  ('m-web-leads-1', 'p-web', 'channel', 'c-web-leads', 'u-4',
   'Draft staffing plan for Q1 is in the drive. Let''s go through it before Thursday''s demo.',
   UTC_TIMESTAMP(3) - INTERVAL 172800 SECOND);
