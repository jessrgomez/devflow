-- Account lifecycle: deactivation date, soft removal and an audit log of account operations.
--
-- users.deactivated_at  when the account was last deactivated (NULL while active). An account can be
--                       removed once it has been deactivated, without interruption, for 30 days.
-- users.deleted_at      when an admin removed the account (soft deletion: the row and everything that
--                       refers to it stay, so tickets, comments, test runs and history keep their names).
-- audit_log             who did what to which account, and when (admins can read it). actor_id is NULL
--                       for what the system did, such as creating the first admin.

ALTER TABLE users
  ADD COLUMN deactivated_at DATETIME(3) NULL AFTER active,
  ADD COLUMN deleted_at     DATETIME(3) NULL AFTER deactivated_at,
  ADD KEY idx_users_lifecycle (active, deleted_at, deactivated_at);

-- Accounts deactivated before this migration have no recorded date: count from now, so none of them
-- becomes removable sooner than 30 days after the policy started.
UPDATE users SET deactivated_at = UTC_TIMESTAMP(3) WHERE active = FALSE;

CREATE TABLE audit_log (
  id           VARCHAR(40)  NOT NULL,
  actor_id     VARCHAR(40)  NULL,
  action       VARCHAR(40)  NOT NULL,
  target_type  VARCHAR(20)  NOT NULL,
  target_id    VARCHAR(40)  NOT NULL,
  summary      VARCHAR(255) NOT NULL,
  created_at   DATETIME(3)  NOT NULL,
  PRIMARY KEY (id),
  KEY idx_audit_target (target_type, target_id, created_at),
  KEY idx_audit_created (created_at),
  CONSTRAINT fk_audit_actor FOREIGN KEY (actor_id) REFERENCES users (id)
);
