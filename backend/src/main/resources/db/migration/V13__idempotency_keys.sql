-- Idempotency-Key (groundwork for the Android app, which retries changes after a lost connection):
-- the first answer to a change sent with a key is kept, and the same request sent again with that
-- key gets the same answer instead of being applied twice. Keys belong to the user who sent them.
-- Only successful answers are kept, for 30 days (IdempotencyStore). Nothing else reads this table.

CREATE TABLE idempotency_keys (
  user_id          VARCHAR(40)   NOT NULL,
  idempotency_key  VARCHAR(255)  NOT NULL,
  -- SHA-256 of the method, path and body: the same key with another request is refused (422).
  request_hash     CHAR(64)      NOT NULL,
  -- 'in_progress' while the first request runs, then 'done' with its answer.
  state            VARCHAR(12)   NOT NULL,
  response_status  INT           NULL,
  response_type    VARCHAR(255)  NULL,
  response_body    MEDIUMBLOB    NULL,
  created_at       DATETIME(3)   NOT NULL,
  PRIMARY KEY (user_id, idempotency_key),
  KEY idx_idempotency_keys_created (created_at)
);
