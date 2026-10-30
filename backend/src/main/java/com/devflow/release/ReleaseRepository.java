package com.devflow.release;

import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ReleaseRepository extends JpaRepository<Release, String> {

    List<Release> findByProjectIdOrderByCreatedAtDesc(String projectId);

    /** Global search: releases by version, name, or their project's name or key. */
    @Query("""
            select r from Release r
            where (lower(r.version) like :pattern escape '!' or lower(r.name) like :pattern escape '!'
              or r.projectId in (select p.id from Project p
                                 where lower(p.name) like :pattern escape '!' or lower(p.key) like :pattern escape '!'))
              and r.projectId in :projectIds
            order by case when lower(r.version) = :exact then 0
                          when lower(r.version) like :prefix escape '!' then 1
                          when lower(r.name) like :pattern escape '!' then 2
                          else 3 end, r.createdAt desc""")
    List<Release> search(String pattern, String prefix, String exact, Collection<String> projectIds, Limit limit);
}
