-- DEV and UAT databases on a developer's own MySQL (docs/environments/database-isolation.md).
-- Run once as MySQL root, after replacing every __..._PASSWORD__ with its own long random value
-- (e.g. node -e "console.log(require('crypto').randomBytes(24).toString('hex'))").
-- Never commit the filled-in copy. Creates nothing that exists already; drops nothing.
--
-- Each environment has two accounts, and each account reaches only its own database:
--   *_app        what the running backend uses: rows only (no CREATE, ALTER or DROP)
--   *_migration  what Flyway uses (SPRING_FLYWAY_USER): the schema
-- So a DEV backend, even pointed at devflow_uat by mistake, is refused by MySQL itself.

CREATE DATABASE IF NOT EXISTS devflow_dev CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS devflow_uat CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- The API connects to localhost, which MySQL may see as either name.
CREATE USER IF NOT EXISTS 'devflow_dev_app'@'localhost'       IDENTIFIED BY '__DEV_APP_PASSWORD__';
CREATE USER IF NOT EXISTS 'devflow_dev_app'@'127.0.0.1'       IDENTIFIED BY '__DEV_APP_PASSWORD__';
CREATE USER IF NOT EXISTS 'devflow_dev_migration'@'localhost' IDENTIFIED BY '__DEV_MIGRATION_PASSWORD__';
CREATE USER IF NOT EXISTS 'devflow_dev_migration'@'127.0.0.1' IDENTIFIED BY '__DEV_MIGRATION_PASSWORD__';
CREATE USER IF NOT EXISTS 'devflow_uat_app'@'localhost'       IDENTIFIED BY '__UAT_APP_PASSWORD__';
CREATE USER IF NOT EXISTS 'devflow_uat_app'@'127.0.0.1'       IDENTIFIED BY '__UAT_APP_PASSWORD__';
CREATE USER IF NOT EXISTS 'devflow_uat_migration'@'localhost' IDENTIFIED BY '__UAT_MIGRATION_PASSWORD__';
CREATE USER IF NOT EXISTS 'devflow_uat_migration'@'127.0.0.1' IDENTIFIED BY '__UAT_MIGRATION_PASSWORD__';

GRANT SELECT, INSERT, UPDATE, DELETE ON devflow_dev.* TO 'devflow_dev_app'@'localhost', 'devflow_dev_app'@'127.0.0.1';
GRANT ALL PRIVILEGES ON devflow_dev.* TO 'devflow_dev_migration'@'localhost', 'devflow_dev_migration'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON devflow_uat.* TO 'devflow_uat_app'@'localhost', 'devflow_uat_app'@'127.0.0.1';
GRANT ALL PRIVILEGES ON devflow_uat.* TO 'devflow_uat_migration'@'localhost', 'devflow_uat_migration'@'127.0.0.1';
