package com.devflow.task;

import java.util.Collection;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface TaskRepository extends JpaRepository<Task, String> {

    List<Task> findByProjectIdOrderByNumberAsc(String projectId);

    /**
     * The task, locked until the transaction ends (SELECT ... FOR UPDATE), read as last saved rather than
     * as the transaction's snapshot: two edits of the same task run one after the other, and the second
     * one changes its fields on top of the first one's instead of writing back an outdated copy.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Task t where t.id = :id")
    Optional<Task> findByIdForUpdate(String id);

    List<Task> findByAssigneeIdOrderByUpdatedAtDesc(String assigneeId);

    /** Tasks by key (WEB-142), for Git links. Keys that don't exist are left out. */
    List<Task> findByKeyIn(Collection<String> keys);

    /** The highest task number in the project, or 0 (the next task is this plus one). */
    @Query("select coalesce(max(t.number), 0) from Task t where t.projectId = :projectId")
    int findMaxNumber(String projectId);

    /** Per project: all tasks, open tasks, all bugs, open bugs. Projects without tasks have no row. */
    @Query("""
            select new com.devflow.task.TaskCounts(t.projectId, count(t),
                sum(case when t.status <> 'done' then 1 else 0 end),
                sum(case when t.type = 'bug' then 1 else 0 end),
                sum(case when t.status <> 'done' and t.type = 'bug' then 1 else 0 end))
            from Task t group by t.projectId""")
    List<TaskCounts> countByProject();

    /**
     * Global search: tasks (bugs = false) or bugs (bugs = true) whose key, title or description contains
     * the pattern, whose status or priority is one of the given values, or whose assignee's name matches.
     * Exact key first, then keys starting with the text, then title matches, then the rest by last change.
     */
    @Query("""
            select t from Task t
            where ((:bugs = true and t.type = 'bug') or (:bugs = false and t.type <> 'bug'))
              and t.projectId in :projectIds
              and (lower(t.key) like :pattern escape '!' or lower(t.title) like :pattern escape '!'
                or lower(t.description) like :pattern escape '!'
                or t.status in :statuses or t.priority in :priorities
                or t.assigneeId in (select u.id from User u where lower(u.name) like :pattern escape '!'))
            order by case when lower(t.key) = :exact then 0
                          when lower(t.key) like :prefix escape '!' then 1
                          when lower(t.title) like :pattern escape '!' then 2
                          else 3 end, t.updatedAt desc""")
    List<Task> search(boolean bugs, String pattern, String prefix, String exact, Collection<String> statuses,
            Collection<String> priorities, Collection<String> projectIds, Limit limit);
}
