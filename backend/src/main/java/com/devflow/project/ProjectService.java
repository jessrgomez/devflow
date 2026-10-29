package com.devflow.project;

import com.devflow.auth.AccessPolicy;
import com.devflow.common.NotFoundException;
import com.devflow.common.PatchBody;
import com.devflow.common.Text;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.task.TaskCounts;
import com.devflow.task.TaskRepository;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import com.devflow.user.UserResponse;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectService {

    private final ProjectRepository projects;
    private final UserRepository users;
    private final TaskRepository tasks;
    private final AccessPolicy access;
    private final LiveUpdates live;

    public ProjectService(ProjectRepository projects, UserRepository users, TaskRepository tasks,
            AccessPolicy access, LiveUpdates live) {
        this.projects = projects;
        this.users = users;
        this.tasks = tasks;
        this.access = access;
        this.live = live;
    }

    /** The project, or a 404. For the services that work inside a project. */
    @Transactional(readOnly = true)
    public Project require(String projectId) {
        return projects.findById(projectId)
                .orElseThrow(() -> new NotFoundException("Project \"" + projectId + "\" was not found."));
    }

    /** The project with this key (WEB), if there is one. */
    @Transactional(readOnly = true)
    public Optional<Project> findByKey(String key) {
        return projects.findByKey(key);
    }

    /** Like {@link #require} but locks the project row until the transaction ends (see ProjectRepository). */
    @Transactional
    public Project requireForUpdate(String projectId) {
        return projects.findByIdForUpdate(projectId)
                .orElseThrow(() -> new NotFoundException("Project \"" + projectId + "\" was not found."));
    }

    @Transactional(readOnly = true)
    public List<ProjectResponse> list() {
        return projects.findAllByOrderByNameAsc().stream().map(ProjectResponse::from).toList();
    }

    /** The project's members, in the project's order. */
    @Transactional(readOnly = true)
    public List<UserResponse> members(String projectId) {
        List<String> memberIds = require(projectId).getMemberIds();
        Map<String, User> byId = users.findAllByIdAsMap(memberIds);
        return memberIds.stream().map(byId::get).filter(Objects::nonNull).map(UserResponse::from).toList();
    }

    /** Task counts per project, in the same order as {@link #list()}. */
    @Transactional(readOnly = true)
    public List<ProjectStatsResponse> stats() {
        Map<String, TaskCounts> counts = tasks.countByProject().stream()
                .collect(Collectors.toMap(TaskCounts::projectId, Function.identity()));
        return projects.findAllByOrderByNameAsc().stream()
                .map(project -> {
                    TaskCounts count = counts.get(project.getId());
                    if (count == null) {
                        return new ProjectStatsResponse(project.getId(), 0, 0, 0, 0);
                    }
                    return new ProjectStatsResponse(project.getId(), count.total(), count.open(),
                            count.total() - count.open(), count.openBugs());
                })
                .toList();
    }

    @Transactional
    public ProjectResponse create(ProjectRequest request) {
        access.requireManageProjects();
        ProjectValidator.Values values = new ProjectValidator.Values(Text.trim(request.name()),
                Objects.requireNonNullElse(request.key(), ""), Text.trim(request.description()), request.color(),
                distinct(request.memberIds()));
        validate(values, true, List.of(), null);

        Project project = new Project("p-" + values.key().toLowerCase(Locale.ROOT), values.key());
        apply(project, values);
        ProjectResponse saved = ProjectResponse.from(projects.save(project));
        live.projectSaved(saved);
        return saved;
    }

    /** Changes any of name, description, color, memberIds. The key can't change: every task key is built from it. */
    @Transactional
    public ProjectResponse update(String projectId, PatchBody changes) {
        access.requireManageProjects();
        Project project = require(projectId);
        String key = changes.string("key", project.getKey());
        if (!project.getKey().equals(key)) {
            throw ValidationException.of("key", "The key can’t change after the project is created.");
        }
        ProjectValidator.Values values = new ProjectValidator.Values(
                Text.trim(changes.string("name", project.getName())),
                project.getKey(),
                Text.trim(changes.string("description", project.getDescription())),
                changes.string("color", project.getColor()),
                distinct(changes.stringList("memberIds", project.getMemberIds())));
        validate(values, false, project.getMemberIds(), project.getId());

        apply(project, values);
        ProjectResponse saved = ProjectResponse.from(project);
        live.projectSaved(saved);
        return saved;
    }

    /**
     * @param currentMemberIds  the project's members before this change: removed people can't join a
     *                          project, but ones already on it may stay until someone takes them off
     */
    private void validate(ProjectValidator.Values values, boolean isNew, List<String> currentMemberIds,
            String editingProjectId) {
        List<Project> others = projects.findAll().stream()
                .filter(project -> !project.getId().equals(editingProjectId))
                .toList();
        Set<String> knownUserIds = users.findAllByIdAsMap(values.memberIds()).values().stream()
                .filter(user -> !user.isRemoved() || currentMemberIds.contains(user.getId()))
                .map(User::getId)
                .collect(Collectors.toSet());
        ProjectValidator.validate(values, isNew, others, knownUserIds).throwIfAny();
    }

    private static void apply(Project project, ProjectValidator.Values values) {
        project.setName(values.name());
        project.setDescription(values.description());
        project.setColor(values.color());
        project.setMemberIds(values.memberIds());
    }

    /** The IDs without repeats or nulls, in their original order. */
    private static List<String> distinct(List<String> ids) {
        if (ids == null) {
            return List.of();
        }
        return ids.stream().filter(Objects::nonNull).distinct().toList();
    }
}
