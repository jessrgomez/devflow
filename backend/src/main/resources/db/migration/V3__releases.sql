-- Phase 9: releases, deployments and Git links.
--
-- releases:     a version of one project (2.14.0) that tasks are planned into.
--               status: planned | released  (released by a successful production deployment)
-- tasks:        release_id, the release a task ships in (NULL: not planned into one)
-- deployments:  a release deployed to an environment, recorded by hand or by CI.
--               environment: staging | production   status: succeeded | failed   source: manual | ci
-- git_links:    commits and pull requests that mention a task key (from the GitHub webhook).
--               kind: commit | pull_request   state: open | merged | closed (pull requests only)
-- activity:     actor_id becomes optional, for what CI and GitHub do (shown as "CI").

CREATE TABLE releases (
  id              VARCHAR(40)   NOT NULL,
  project_id      VARCHAR(40)   NOT NULL,
  version         VARCHAR(30)   NOT NULL,
  name            VARCHAR(80)   NOT NULL DEFAULT '',
  description     VARCHAR(2000) NOT NULL DEFAULT '',
  target_date     DATE          NULL,
  status          VARCHAR(10)   NOT NULL,
  released_at     DATETIME(3)   NULL,
  released_by_id  VARCHAR(40)   NULL,
  created_by_id   VARCHAR(40)   NULL,
  created_at      DATETIME(3)   NOT NULL,
  updated_at      DATETIME(3)   NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_releases_version (project_id, version),
  CONSTRAINT fk_releases_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT fk_releases_released_by FOREIGN KEY (released_by_id) REFERENCES users (id),
  CONSTRAINT fk_releases_created_by FOREIGN KEY (created_by_id) REFERENCES users (id)
);

ALTER TABLE tasks
  ADD COLUMN release_id VARCHAR(40) NULL AFTER sprint_id,
  ADD KEY idx_tasks_release (release_id),
  ADD CONSTRAINT fk_tasks_release FOREIGN KEY (release_id) REFERENCES releases (id);

CREATE TABLE deployments (
  id              VARCHAR(40)   NOT NULL,
  release_id      VARCHAR(40)   NOT NULL,
  project_id      VARCHAR(40)   NOT NULL,
  environment     VARCHAR(12)   NOT NULL,
  status          VARCHAR(10)   NOT NULL,
  source          VARCHAR(10)   NOT NULL,
  commit_sha      VARCHAR(40)   NULL,
  url             VARCHAR(2048) NULL,
  notes           VARCHAR(500)  NOT NULL DEFAULT '',
  deployed_by_id  VARCHAR(40)   NULL,
  deployed_at     DATETIME(3)   NOT NULL,
  PRIMARY KEY (id),
  KEY idx_deployments_project (project_id, deployed_at),
  KEY idx_deployments_release (release_id),
  CONSTRAINT fk_deployments_release FOREIGN KEY (release_id) REFERENCES releases (id),
  CONSTRAINT fk_deployments_project FOREIGN KEY (project_id) REFERENCES projects (id),
  CONSTRAINT fk_deployments_deployed_by FOREIGN KEY (deployed_by_id) REFERENCES users (id)
);

CREATE TABLE git_links (
  id           VARCHAR(40)   NOT NULL,
  task_id      VARCHAR(40)   NOT NULL,
  project_id   VARCHAR(40)   NOT NULL,
  kind         VARCHAR(12)   NOT NULL,
  repository   VARCHAR(140)  NOT NULL,
  external_id  VARCHAR(64)   NOT NULL,
  title        VARCHAR(300)  NOT NULL,
  url          VARCHAR(2048) NOT NULL,
  author       VARCHAR(100)  NOT NULL DEFAULT '',
  state        VARCHAR(10)   NULL,
  created_at   DATETIME(3)   NOT NULL,
  updated_at   DATETIME(3)   NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_git_links (task_id, kind, repository, external_id),
  KEY idx_git_links_project (project_id),
  CONSTRAINT fk_git_links_task FOREIGN KEY (task_id) REFERENCES tasks (id),
  CONSTRAINT fk_git_links_project FOREIGN KEY (project_id) REFERENCES projects (id)
);

ALTER TABLE activity MODIFY actor_id VARCHAR(40) NULL;
