-- Meeting attachments: files kept with a meeting (screenshots, specs, reports, slides, test evidence),
-- stored like bug attachments and QA evidence: the details in one table, the bytes in another, so
-- listing a meeting's files never loads their contents. Additive: two new tables only.
--
-- meeting_attachments        one row per file. name is the file's own name (without any folder);
--                            content_type is the type the server chose from the extension (never the
--                            uploader's); content_sha256 is the bytes' SHA-256, unique per meeting, so
--                            the same file can't be attached to a meeting twice; announced_at is when
--                            the people invited were notified about it (DevFlow's page uploads files
--                            one by one and announces them together once all are done; NULL until
--                            then, so a file is announced once). Rows go with their meeting (meetings
--                            aren't deleted by the app today, only cancelled).
-- meeting_attachment_files   the bytes, one row per attachment, removed with it.

CREATE TABLE meeting_attachments (
  id              VARCHAR(40)  NOT NULL,
  meeting_id      VARCHAR(40)  NOT NULL,
  name            VARCHAR(255) NOT NULL,
  content_type    VARCHAR(100) NOT NULL,
  size            BIGINT       NOT NULL,
  content_sha256  VARCHAR(64)  NOT NULL,
  uploaded_by_id  VARCHAR(40)  NOT NULL,
  created_at      DATETIME(3)  NOT NULL,
  announced_at    DATETIME(3)  NULL,
  PRIMARY KEY (id),
  KEY idx_meeting_attachments_meeting (meeting_id, created_at),
  UNIQUE KEY uk_meeting_attachments_content (meeting_id, content_sha256),
  CONSTRAINT fk_meeting_attachments_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id) ON DELETE CASCADE,
  CONSTRAINT fk_meeting_attachments_uploader FOREIGN KEY (uploaded_by_id) REFERENCES users (id)
);

CREATE TABLE meeting_attachment_files (
  attachment_id  VARCHAR(40)  NOT NULL,
  content        LONGBLOB     NOT NULL,
  PRIMARY KEY (attachment_id),
  CONSTRAINT fk_meeting_attachment_files FOREIGN KEY (attachment_id) REFERENCES meeting_attachments (id)
    ON DELETE CASCADE
);
