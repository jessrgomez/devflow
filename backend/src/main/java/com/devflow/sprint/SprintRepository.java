package com.devflow.sprint;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SprintRepository extends JpaRepository<Sprint, String> {

    /** The sprint running on {@code day} (the latest one to start, if several overlap). */
    @Query("""
            select s from Sprint s
            where s.projectId = :projectId and s.startDate <= :day and s.endDate >= :day
            order by s.startDate desc limit 1""")
    Optional<Sprint> findRunningOn(String projectId, LocalDate day);

    /** The project's sprints, the latest to start first (the Sprint Review's sprint picker). */
    List<Sprint> findByProjectIdOrderByStartDateDesc(String projectId);
}
