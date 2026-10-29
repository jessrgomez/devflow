package com.devflow.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditRepository extends JpaRepository<AuditEntry, String> {

    Page<AuditEntry> findByTargetTypeAndTargetIdOrderByCreatedAtDesc(String targetType, String targetId,
            Pageable pageable);

    Page<AuditEntry> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
