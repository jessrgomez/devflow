package com.devflow.project;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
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

    /** The IDs of every project. */
    @Query("select p.id from Project p")
    List<String> findAllIds();

    /** The projects this person is a member of. */
    @Query("select p.id from Project p join p.members m where m.userId = :userId")
    List<String> findIdsWithMember(String userId);

    /** The project's member IDs, without loading the project (live updates use it outside a transaction). */
    @Query("select m.userId from Project p join p.members m where p.id = :projectId")
    List<String> findMemberIds(String projectId);

    /** Global search: projects (among projectIds) whose key, name or description contains the pattern. */
    @Query("""
            select p from Project p
            where (lower(p.key) like :pattern escape '!' or lower(p.name) like :pattern escape '!'
              or lower(p.description) like :pattern escape '!')
              and p.id in :projectIds
            order by case when lower(p.key) = :exact then 0
                          when lower(p.key) like :prefix escape '!' then 1
                          when lower(p.name) like :pattern escape '!' then 2
                          else 3 end, p.name""")
    List<Project> search(String pattern, String prefix, String exact, Collection<String> projectIds, Limit limit);
}
