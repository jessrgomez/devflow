package com.devflow.bug;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface BugAttachmentRepository extends JpaRepository<BugAttachment, String> {

    List<BugAttachment> findByTaskIdOrderByCreatedAtAscIdAsc(String taskId);

    long countByTaskId(String taskId);
}
