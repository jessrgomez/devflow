-- Phase 7: accounts. Every person gets a workspace role, can be deactivated,
-- and signs in with a password (stored only as a salted BCrypt hash).
--
-- role:  admin | manager | member | viewer   (see com.devflow.auth.Role)
-- password_hash: NULL means the person can't sign in (e.g. imported without a password).
-- password_changed_at: sessions that started before this time are signed out.

ALTER TABLE users
  ADD COLUMN role                 VARCHAR(10)  NOT NULL DEFAULT 'member' AFTER avatar_color,
  ADD COLUMN active               BOOLEAN      NOT NULL DEFAULT TRUE     AFTER role,
  ADD COLUMN password_hash        VARCHAR(100) NULL                      AFTER active,
  ADD COLUMN password_changed_at  DATETIME(3)  NULL                      AFTER password_hash;
