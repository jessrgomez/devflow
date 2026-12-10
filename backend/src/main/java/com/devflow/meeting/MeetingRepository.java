package com.devflow.meeting;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MeetingRepository extends JpaRepository<Meeting, String> {

    /** The project's meetings that aren't cancelled and start before {@code before}, oldest first. */
    @Query("select m from Meeting m where m.projectId = :projectId and m.cancelledAt is null and m.startsAt < :before"
            + " order by m.startsAt asc")
    List<Meeting> findActive(@Param("projectId") String projectId, @Param("before") Instant before);

    /** The project's meetings that started before {@code before}, cancelled ones too (past meetings). */
    @Query("select m from Meeting m where m.projectId = :projectId and m.startsAt < :before order by m.startsAt asc")
    List<Meeting> findStartedBefore(@Param("projectId") String projectId, @Param("before") Instant before);

    /** The same across these projects. */
    @Query("select m from Meeting m where m.projectId in :projectIds and m.cancelledAt is null"
            + " and m.startsAt < :before order by m.startsAt asc")
    List<Meeting> findActiveIn(@Param("projectIds") Collection<String> projectIds, @Param("before") Instant before);

    /**
     * Meetings that may have an occurrence starting in (after, before]: not cancelled, first start
     * before the window ends, and either repeating or starting after {@code after}.
     */
    @Query("select m from Meeting m where m.cancelledAt is null and m.startsAt <= :before"
            + " and (m.repeat <> 'none' or m.startsAt > :after)")
    List<Meeting> findDueForReminders(@Param("after") Instant after, @Param("before") Instant before);
}
