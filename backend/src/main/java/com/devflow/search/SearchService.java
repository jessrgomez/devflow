package com.devflow.search;

import com.devflow.common.Like;
import com.devflow.common.Text;
import com.devflow.common.ValidationException;
import com.devflow.project.Project;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.project.ProjectRepository;
import com.devflow.project.ProjectService;
import com.devflow.qa.TestCase;
import com.devflow.qa.TestCaseRepository;
import com.devflow.release.Release;
import com.devflow.release.ReleaseRepository;
import com.devflow.task.Task;
import com.devflow.task.TaskMeta;
import com.devflow.task.TaskRepository;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Global search (GET /api/search): tasks, bugs, projects, people, test cases and
 * releases matching the text, case-insensitively, up to `limit` per category.
 *
 * Who sees what: only the projects the signed-in user can see (their own; every
 * project for admins and managers, see AccessPolicy), and their tasks, bugs, test
 * cases and releases. People are limited to accounts that can sign in (deactivated
 * and removed ones are left out) who share one of those projects (everyone for
 * admins and managers), and nothing admin-only (account states, the audit log) is
 * ever searched.
 *
 * One query per category, each with the user's text as a parameter (never part of
 * the query) and % and _ escaped. Results: exact ID first, then IDs starting with
 * the text, then title matches, then the rest.
 */
@Service
public class SearchService {

    static final int MIN_LENGTH = 2;
    static final int MAX_LENGTH = 100;
    static final int LIMIT_DEFAULT = 5;
    static final int LIMIT_MAX = 10;
    private static final int SUBTITLE_MAX = 120;
    /** Status and priority words are only matched from this many letters on ("in" would match half the board). */
    private static final int WORD_MATCH_MIN = 4;
    /** IN () can't be empty; no status or priority is "". */
    private static final List<String> NONE = List.of("");
    /** No project has this ID: used when the user can see no project at all. */
    private static final List<String> NO_PROJECT = List.of("-");

    /** One result. `key` is the visible ID (WEB-142, TC-342, 2.14.0); the frontend builds the link from it. */
    public record SearchResult(String type, String id, String key, String title, String subtitle, String status,
            String projectKey) {
    }

    /** `truncated` lists the categories that had more matches than `limit`. */
    public record SearchResponse(String query, List<SearchResult> results, int total, List<String> truncated) {
    }

    private final TaskRepository tasks;
    private final ProjectRepository projects;
    private final UserRepository users;
    private final TestCaseRepository testCases;
    private final ReleaseRepository releases;
    private final ProjectService projectService;
    private final AccessPolicy access;

    public SearchService(TaskRepository tasks, ProjectRepository projects, UserRepository users,
            TestCaseRepository testCases, ReleaseRepository releases, ProjectService projectService,
            AccessPolicy access) {
        this.tasks = tasks;
        this.projects = projects;
        this.users = users;
        this.testCases = testCases;
        this.releases = releases;
        this.projectService = projectService;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public SearchResponse search(String rawQuery, int limit) {
        String query = Text.trim(rawQuery);
        if (query.length() > MAX_LENGTH) {
            throw ValidationException.of("q", "Search for " + MAX_LENGTH + " characters or fewer.");
        }
        if (query.length() < MIN_LENGTH) {
            return new SearchResponse(query, List.of(), 0, List.of());
        }
        int perType = Math.clamp(limit, 1, LIMIT_MAX);
        Limit fetch = Limit.of(perType + 1); // one more, to know whether there are more
        String pattern = Like.contains(query);
        String prefix = Like.startsWith(query);
        String exact = query.toLowerCase(Locale.ROOT);

        // Only the projects the signed-in user can see (a placeholder ID keeps "in :projectIds" valid when none).
        List<String> visible = projectService.visibleProjectIds();
        List<String> projectIds = visible.isEmpty() ? NO_PROJECT : visible;
        Map<String, Project> projectsById = projects.findAll().stream()
                .collect(Collectors.toMap(Project::getId, Function.identity()));
        List<String> statuses = matchingWords(exact, TaskMeta.STATUS_LABELS);
        List<String> priorities = matchingWords(exact,
                TaskMeta.PRIORITIES.stream().collect(Collectors.toMap(Function.identity(), Function.identity())));

        // Bugs, test cases and releases: only in the projects whose module the user can see.
        List<String> bugProjectIds = orNone(projectService.visibleProjectIds(ProjectPermission.VIEW_BUGS));
        List<String> qaProjectIds = orNone(projectService.visibleProjectIds(ProjectPermission.VIEW_QA));
        List<String> releaseProjectIds = orNone(projectService.visibleProjectIds(ProjectPermission.VIEW_RELEASES));

        List<Task> taskHits = tasks.search(false, pattern, prefix, exact, statuses, NONE, projectIds, fetch);
        List<Task> bugHits = tasks.search(true, pattern, prefix, exact, statuses, priorities, bugProjectIds, fetch);
        Map<String, User> assignees = users.findAllByIdAsMap(Stream.concat(taskHits.stream(), bugHits.stream())
                .map(Task::getAssigneeId).filter(Objects::nonNull).toList());

        Collector results = new Collector(perType);
        results.add("task", taskHits, task -> taskResult("task", task, projectsById, assignees));
        results.add("bug", bugHits, task -> taskResult("bug", task, projectsById, assignees));
        results.add("project", projects.search(pattern, prefix, exact, projectIds, fetch), project -> new SearchResult(
                "project", project.getId(), project.getKey(), project.getName(),
                Text.truncate(Text.trim(project.getDescription()), SUBTITLE_MAX), null, project.getKey()));
        results.add("person", users.searchPeople(pattern, prefix, exact, access.seesEveryProject(), projectIds, fetch), user -> new SearchResult(
                "person", user.getId(), null, user.getName(), joined(user.getTitle(), user.getEmail()),
                user.getRole().value(), null));
        results.add("testCase", testCases.search(pattern, prefix, exact, qaProjectIds, fetch),
                testCase -> testCaseResult(testCase, projectsById));
        results.add("release", releases.search(pattern, prefix, exact, releaseProjectIds, fetch),
                release -> releaseResult(release, projectsById));
        return new SearchResponse(query, results.items, results.items.size(), results.truncated);
    }

    private static List<String> orNone(List<String> projectIds) {
        return projectIds.isEmpty() ? NO_PROJECT : projectIds;
    }

    /** Status or priority keys whose label starts with the text (from 4 letters), or equals it. */
    static List<String> matchingWords(String text, Map<String, String> labelsByKey) {
        String normalized = text.replace(' ', '_');
        List<String> keys = labelsByKey.entrySet().stream()
                .filter(entry -> entry.getKey().equals(normalized)
                        || entry.getValue().toLowerCase(Locale.ROOT).equals(text)
                        || (text.length() >= WORD_MATCH_MIN
                                && entry.getValue().toLowerCase(Locale.ROOT).startsWith(text)))
                .map(Map.Entry::getKey)
                .toList();
        return keys.isEmpty() ? NONE : keys;
    }

    private static SearchResult taskResult(String type, Task task, Map<String, Project> projectsById,
            Map<String, User> assignees) {
        Project project = projectsById.get(task.getProjectId());
        User assignee = task.getAssigneeId() == null ? null : assignees.get(task.getAssigneeId());
        String projectName = project == null ? null : project.getName();
        return new SearchResult(type, task.getId(), task.getKey(), task.getTitle(),
                joined(projectName, assignee == null ? "Unassigned" : assignee.getName()), task.getStatus(),
                project == null ? null : project.getKey());
    }

    private static SearchResult testCaseResult(TestCase testCase, Map<String, Project> projectsById) {
        Project project = projectsById.get(testCase.getProjectId());
        return new SearchResult("testCase", testCase.getId(), testCase.getKey(), testCase.getTitle(),
                joined(project == null ? null : project.getName(), testCase.getSuite()), null,
                project == null ? null : project.getKey());
    }

    private static SearchResult releaseResult(Release release, Map<String, Project> projectsById) {
        Project project = projectsById.get(release.getProjectId());
        String title = release.getName().isEmpty() ? release.label() : release.label() + " · " + release.getName();
        return new SearchResult("release", release.getId(), release.getVersion(), title,
                project == null ? null : project.getName(), release.getStatus(),
                project == null ? null : project.getKey());
    }

    /** "Customer Portal · Alex Rivera", leaving out empty parts. */
    private static String joined(String first, String second) {
        String a = Text.trim(first);
        String b = Text.trim(second);
        if (a.isEmpty()) {
            return b;
        }
        return b.isEmpty() ? a : a + " · " + b;
    }

    /** Keeps at most `perType` results per category, in category order, and notes which had more. */
    private static final class Collector {
        final List<SearchResult> items = new ArrayList<>();
        final List<String> truncated = new ArrayList<>();
        final int perType;

        Collector(int perType) {
            this.perType = perType;
        }

        <T> void add(String type, List<T> hits, Function<T, SearchResult> toResult) {
            hits.stream().limit(perType).map(toResult).forEach(items::add);
            if (hits.size() > perType) {
                truncated.add(type);
            }
        }
    }
}
