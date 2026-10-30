package com.devflow.bug;

import org.springframework.data.jpa.repository.JpaRepository;

interface BugAttachmentFileRepository extends JpaRepository<BugAttachmentFile, String> {
}
