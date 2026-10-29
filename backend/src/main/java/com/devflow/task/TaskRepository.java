package com.devflow.task;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TaskRepository extends JpaRepository<Task, String> {

    List<Task> findByProjectIdOrderByNumberAsc(String projectId);

    List<Task> findByAssigneeIdOrderByUpdatedAtDesc(String assigneeId);

    /** Tasks by key (WEB-142), for Git links. Keys that don't exist are left out. */
    List<Task> findByKeyIn(Collection<String> keys);

    /** The highest task number in the project, or 0 (the next task is this plus one). */
    @Query("select coalesce(max(t.number), 0) from Task t where t.projectId = :projectId")
    int findMaxNumber(String projectId);

    /** Per project: all tasks, open tasks, open bugs. Projects without tasks have no row. */
    @Query("""
            select new com.devflow.task.TaskCounts(t.projectId, count(t),
                sum(case when t.status <> 'done' then 1 else 0 end),
                sum(case when t.status <> 'done' and t.type = 'bug' then 1 else 0 end))
            from Task t group by t.projectId""")
    List<TaskCounts> countByProject();
}
