package com.devflow.qa;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface EvidenceRepository extends JpaRepository<Evidence, String> {

    List<Evidence> findByResultIdInOrderByPositionAsc(Collection<String> resultIds);
}
