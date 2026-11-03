-- Phase 4b: private channels. A private channel is only seen by its members (channel_members),
-- whatever their workspace role: admins and managers who aren't members don't see it either.
-- Existing channels stay public (every project member reads and posts in them).
ALTER TABLE channels
  ADD COLUMN is_private BOOLEAN NOT NULL DEFAULT FALSE AFTER description;

CREATE TABLE channel_members (
  channel_id  VARCHAR(40) NOT NULL,
  user_id     VARCHAR(40) NOT NULL,
  PRIMARY KEY (channel_id, user_id),
  KEY idx_channel_members_user (user_id),
  CONSTRAINT fk_channel_members_channel FOREIGN KEY (channel_id) REFERENCES channels (id) ON DELETE CASCADE,
  CONSTRAINT fk_channel_members_user FOREIGN KEY (user_id) REFERENCES users (id)
);
