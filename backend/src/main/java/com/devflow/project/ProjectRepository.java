package com.devflow.project;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ProjectRepository extends JpaRepository<Project, String> {

    List<Project> findAllByOrderByNameAsc();

    boolean existsByKey(String key);

    Optional<Project> findByKey(String key);

    /**
     * Locks the project row until the transaction ends. Used while numbering a
     * new task or test case, so two saves at once can't both take WEB-153.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Project p where p.id = :id")
    Optional<Project> findByIdForUpdate(String id);
}
