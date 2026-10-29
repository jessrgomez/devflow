package com.devflow.release;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReleaseRepository extends JpaRepository<Release, String> {

    List<Release> findByProjectIdOrderByCreatedAtDesc(String projectId);
}
