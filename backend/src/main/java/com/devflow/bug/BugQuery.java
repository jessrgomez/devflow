package com.devflow.bug;

import com.devflow.bug.BugResponses.BugCounts;
import com.devflow.common.Like;
import com.devflow.task.Task;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The bug list: filters, sorting and one page of results, in the database. The query is
 * put together from fixed pieces; every value the user typed or chose is a parameter.
 */
@Component
class BugQuery {

    static final String UNASSIGNED = "unassigned";

    /** The sort options: newest (default), oldest, severity (most severe first), updated (most recent first). */
    static final Map<String, String> SORTS = Map.of(
            "newest", "t.createdAt desc, t.number desc",
            "oldest", "t.createdAt asc, t.number asc",
            "severity", "case b.severity when 'critical' then 0 when 'major' then 1 when 'minor' then 2 else 3 end,"
                    + " t.updatedAt desc",
            "updated", "t.updatedAt desc");

    /** Validated filters. projectId null means every project; the others are null when not used. */
    record Filters(String projectId, String text, String status, String severity, String priority,
            String assigneeId, String sort, int page, int size) {
    }

    record Row(Task task, BugDetails details) {
    }

    record Result(List<Row> rows, long total) {
    }

    private final EntityManager entityManager;

    BugQuery(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    Result find(Filters filters) {
        Map<String, Object> parameters = new HashMap<>();
        String where = where(filters, parameters);

        TypedQuery<Object[]> query = entityManager.createQuery(
                "select t, b from Task t join BugDetails b on b.taskId = t.id" + where
                        + " order by " + SORTS.get(filters.sort()) + ", t.id",
                Object[].class);
        parameters.forEach(query::setParameter);
        query.setFirstResult(filters.page() * filters.size());
        query.setMaxResults(filters.size());
        List<Row> rows = new ArrayList<>();
        for (Object[] row : query.getResultList()) {
            rows.add(new Row((Task) row[0], (BugDetails) row[1]));
        }

        TypedQuery<Long> count = entityManager.createQuery(
                "select count(t) from Task t join BugDetails b on b.taskId = t.id" + where, Long.class);
        parameters.forEach(count::setParameter);
        return new Result(rows, count.getSingleResult());
    }

    /** The summary cards for the project (or every project when projectId is null). */
    BugCounts count(String projectId) {
        TypedQuery<Object[]> query = entityManager.createQuery(
                "select b.status, count(b) from BugDetails b join Task t on t.id = b.taskId"
                        + (projectId == null ? "" : " where t.projectId = :projectId")
                        + " group by b.status",
                Object[].class);
        if (projectId != null) {
            query.setParameter("projectId", projectId);
        }
        long total = 0;
        long open = 0;
        long inProgress = 0;
        long resolved = 0;
        for (Object[] row : query.getResultList()) {
            String status = (String) row[0];
            long count = (Long) row[1];
            total += count;
            if (BugMeta.OPEN_GROUP.contains(status)) {
                open += count;
            } else if (BugMeta.IN_PROGRESS_GROUP.contains(status)) {
                inProgress += count;
            } else if (BugMeta.RESOLVED_GROUP.contains(status)) {
                resolved += count;
            }
        }
        return new BugCounts(total, open, inProgress, resolved);
    }

    private static String where(Filters filters, Map<String, Object> parameters) {
        List<String> conditions = new ArrayList<>();
        conditions.add("t.type = 'bug'");
        if (filters.projectId() != null) {
            conditions.add("t.projectId = :projectId");
            parameters.put("projectId", filters.projectId());
        }
        if (filters.text() != null) {
            conditions.add("(lower(t.key) like :text escape '!' or lower(t.title) like :text escape '!'"
                    + " or lower(t.description) like :text escape '!')");
            parameters.put("text", Like.contains(filters.text().toLowerCase(Locale.ROOT)));
        }
        if (filters.status() != null) {
            conditions.add("b.status = :status");
            parameters.put("status", filters.status());
        }
        if (filters.severity() != null) {
            conditions.add("b.severity = :severity");
            parameters.put("severity", filters.severity());
        }
        if (filters.priority() != null) {
            conditions.add("t.priority = :priority");
            parameters.put("priority", filters.priority());
        }
        if (UNASSIGNED.equals(filters.assigneeId())) {
            conditions.add("t.assigneeId is null");
        } else if (filters.assigneeId() != null) {
            conditions.add("t.assigneeId = :assigneeId");
            parameters.put("assigneeId", filters.assigneeId());
        }
        return " where " + String.join(" and ", conditions);
    }
}
