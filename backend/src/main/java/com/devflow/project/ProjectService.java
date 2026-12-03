package com.devflow.project;

import com.devflow.audit.AuditService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.Permission;
import com.devflow.auth.ProjectPermission;
import com.devflow.common.CurrentUser;
import com.devflow.common.FieldErrors;
import com.devflow.common.ForbiddenException;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectService {

    /** Published in the creating transaction, so Team Chat can add the project's group (see ChatService). */
    public record ProjectCreated(Project project) {
    }

    private final ProjectRepository projects;
    private final UserRepository users;
    private final TaskRepository tasks;
    private final AccessPolicy access;
    private final LiveUpdates live;
    private final AuditService audit;
    private final CurrentUser currentUser;
    private final ApplicationEventPublisher events;

    public ProjectService(ProjectRepository projects, UserRepository users, TaskRepository tasks,
            AccessPolicy access, LiveUpdates live, AuditService audit, CurrentUser currentUser,
            ApplicationEventPublisher events) {
        this.projects = projects;
        this.users = users;
        this.tasks = tasks;
        this.access = access;
        this.live = live;
        this.audit = audit;
        this.currentUser = currentUser;
        this.events = events;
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

    /** The project, if the signed-in user may see it: 404 when it doesn't exist, 403 when they're not a member. */
    @Transactional(readOnly = true)
    public Project requireVisible(String projectId) {
        Project project = require(projectId);
        access.requireView(project);
        return project;
    }

    /** The projects the signed-in user can see: every project for admins and managers, else their own. */
    @Transactional(readOnly = true)
    public List<String> visibleProjectIds() {
        return access.seesEveryProject() ? projects.findAllIds() : projects.findIdsWithMember(currentUser.id());
    }

    /** The projects the signed-in user can see, by name. */
    @Transactional(readOnly = true)
    public List<ProjectResponse> list() {
        return projects.findAllByOrderByNameAsc().stream()
                .filter(access::canView)
                .map(ProjectResponse::from)
                .toList();
    }

    /** { projectId: [permission keys] } for each project the signed-in user can see (see ProjectPermissions). */
    @Transactional(readOnly = true)
    public Map<String, List<String>> myPermissions() {
        Map<String, List<String>> result = new LinkedHashMap<>();
        myPermissionSets().forEach((projectId, permissions) -> result.put(projectId,
                permissions.stream().map(ProjectPermission::value).toList()));
        return result;
    }

    /** The signed-in user's effective permissions in each project they can see, by project id. */
    @Transactional(readOnly = true)
    public Map<String, Set<ProjectPermission>> myPermissionSets() {
        Map<String, Set<ProjectPermission>> result = new LinkedHashMap<>();
        for (Project project : projects.findAllByOrderByNameAsc()) {
            Set<ProjectPermission> permissions = access.permissionsIn(project);
            if (!permissions.isEmpty()) {
                result.put(project.getId(), permissions);
            }
        }
        return result;
    }

    /** The projects whose module (bugs.view, qa.view...) the signed-in user can see. */
    @Transactional(readOnly = true)
    public List<String> visibleProjectIds(ProjectPermission view) {
        List<String> ids = new ArrayList<>();
        myPermissionSets().forEach((projectId, permissions) -> {
            if (permissions.contains(view)) {
                ids.add(projectId);
            }
        });
        return ids;
    }

    /** The project, if the signed-in user may see it and this module of it (404 / 403 otherwise). */
    @Transactional(readOnly = true)
    public Project requireVisible(String projectId, ProjectPermission view) {
        Project project = require(projectId);
        access.requireModule(project, view);
        return project;
    }

    /** The project's members, in the project's order. */
    @Transactional(readOnly = true)
    public List<UserResponse> members(String projectId) {
        List<String> memberIds = requireVisible(projectId).getMemberIds();
        Map<String, User> byId = users.findAllByIdAsMap(memberIds);
        boolean seesEmails = access.can(Permission.VIEW_USERS);
        String me = currentUser.id();
        return memberIds.stream().map(byId::get).filter(Objects::nonNull)
                .map(user -> UserResponse.of(user, seesEmails || user.getId().equals(me))
                        .withCanWork(access.roleWorks(user.getRole())))
                .toList();
    }

    /**
     * Task counts per project, in the same order as {@link #list()}. Where the signed-in user can't
     * see Issues & Bugs, bugs aren't counted (as they aren't on that person's board either).
     */
    @Transactional(readOnly = true)
    public List<ProjectStatsResponse> stats() {
        Map<String, TaskCounts> counts = tasks.countByProject().stream()
                .collect(Collectors.toMap(TaskCounts::projectId, Function.identity()));
        Map<String, Set<ProjectPermission>> mine = myPermissionSets();
        return projects.findAllByOrderByNameAsc().stream()
                .filter(project -> mine.containsKey(project.getId()))
                .map(project -> {
                    TaskCounts count = counts.get(project.getId());
                    if (count == null) {
                        return new ProjectStatsResponse(project.getId(), 0, 0, 0, 0);
                    }
                    if (!mine.get(project.getId()).contains(ProjectPermission.VIEW_BUGS)) {
                        count = count.withoutBugs();
                    }
                    return new ProjectStatsResponse(project.getId(), count.total(), count.open(),
                            count.total() - count.open(), count.openBugs());
                })
                .toList();
    }

    @Transactional
    public ProjectResponse create(ProjectRequest request) {
        access.requireCreateProjects();
        List<String> memberIds = new ArrayList<>(distinct(request.memberIds()));
        if (!access.seesEveryProject() && !memberIds.contains(currentUser.id())) {
            memberIds.add(0, currentUser.id()); // a manager runs the projects they're on: they join what they create
        }
        ProjectValidator.Values values = new ProjectValidator.Values(Text.trim(request.name()),
                Objects.requireNonNullElse(request.key(), ""), Text.trim(request.description()), request.color(),
                memberIds, null);
        validate(values, true, List.of(), null);

        Project project = new Project("p-" + values.key().toLowerCase(Locale.ROOT), values.key());
        apply(project, values);
        Project created = projects.save(project);
        ProjectResponse saved = ProjectResponse.from(created);
        auditMembers(project, List.of());
        live.projectSaved(saved);
        events.publishEvent(new ProjectCreated(created));
        return saved;
    }

    /**
     * Changes any of name, description, color, memberIds, meetingUrl (the call link: settings.manage_project
     * only; null or "" removes it). The key can't change: every task key is built from it.
     */
    @Transactional
    public ProjectResponse update(String projectId, PatchBody changes) {
        Project project = require(projectId);
        if (!access.has(project, ProjectPermission.UPDATE_PROJECT)) {
            // The project's own settings (Settings > Projects): its Project Manager may change them too.
            access.require(project, ProjectPermission.MANAGE_PROJECT_SETTINGS,
                    "Only managers, admins and the project’s Project Manager can change its settings.");
        }
        if (changes.has("memberIds")) {
            access.requireManageMembers(project);
        }
        String meetingUrl = Text.trimToNull(changes.string("meetingUrl", project.getMeetingUrl()));
        if (!Objects.equals(meetingUrl, project.getMeetingUrl())) {
            access.require(project, ProjectPermission.MANAGE_PROJECT_SETTINGS,
                    "Only managers, admins and the project’s Project Manager can change its call link.");
        }
        String key = changes.string("key", project.getKey());
        if (!project.getKey().equals(key)) {
            throw ValidationException.of("key", "The key can’t change after the project is created.");
        }
        ProjectValidator.Values values = new ProjectValidator.Values(
                Text.trim(changes.string("name", project.getName())),
                project.getKey(),
                Text.trim(changes.string("description", project.getDescription())),
                changes.string("color", project.getColor()),
                distinct(changes.stringList("memberIds", project.getMemberIds())),
                meetingUrl);
        validate(values, false, project.getMemberIds(), project.getId());

        List<ProjectMember> before = project.getMembers();
        if (changes.has("memberIds") && !access.canManageProjects()) {
            // As in updateMembers: removing the Project Manager is the managers' and admins'.
            Map<String, String> rolesBefore = rolesByUser(before);
            Map<String, String> rolesAfter = new LinkedHashMap<>(rolesBefore);
            rolesAfter.keySet().retainAll(values.memberIds());
            if (touchesProjectManager(rolesBefore, rolesAfter)) {
                throw new ForbiddenException("Only managers and admins can add, change or remove a Project Manager.");
            }
        }
        apply(project, values);
        auditMembers(project, before);
        announceRemovals(project, before);
        ProjectResponse saved = ProjectResponse.from(project);
        live.projectSaved(saved);
        return saved;
    }

    /**
     * Replaces the project's members and their project roles. Managers and admins can change
     * anything; the project's Project Manager or Team Lead can too, except that only managers and
     * admins can add, change or remove a Project Manager. Nobody can change their own project role
     * (removing yourself is fine). Every change is written to the audit log.
     */
    @Transactional
    public ProjectResponse updateMembers(String projectId, ProjectMembersRequest request) {
        Project project = requireForUpdate(projectId);
        access.requireManageMembers(project);
        List<ProjectMember> before = project.getMembers();
        List<ProjectMember> after = readMembers(request, before);

        Map<String, String> rolesBefore = rolesByUser(before);
        Map<String, String> rolesAfter = rolesByUser(after);
        String me = currentUser.id();
        if (rolesAfter.containsKey(me) && !Objects.equals(rolesBefore.get(me), rolesAfter.get(me))) {
            throw new ForbiddenException(
                    "You can’t change your own project role. Ask a manager, an admin or another lead.");
        }
        if (!access.canManageProjects() && touchesProjectManager(rolesBefore, rolesAfter)) {
            throw new ForbiddenException("Only managers and admins can add, change or remove a Project Manager.");
        }
        checkRestrictionChanges(before, after, rolesBefore);

        project.setMembers(after);
        auditMembers(project, before);
        announceRemovals(project, before);
        ProjectResponse saved = ProjectResponse.from(project);
        live.projectSaved(saved);
        return saved;
    }

    /**
     * Restrictions (see ProjectPermissions): nobody changes their own, and only managers and admins
     * change those of a Project Manager or of a manager's or admin's membership.
     */
    private void checkRestrictionChanges(List<ProjectMember> before, List<ProjectMember> after,
            Map<String, String> rolesBefore) {
        Map<String, List<String>> restrictionsBefore = restrictionsByUser(before);
        Map<String, User> accounts = users.findAllByIdAsMap(after.stream().map(ProjectMember::userId).toList());
        String manager = ProjectRole.PROJECT_MANAGER.value();
        for (ProjectMember member : after) {
            if (member.restrictions().equals(restrictionsBefore.getOrDefault(member.userId(), List.of()))) {
                continue;
            }
            if (member.userId().equals(currentUser.id())) {
                throw new ForbiddenException(
                        "You can’t change your own restrictions. Ask a manager, an admin or another lead.");
            }
            User account = accounts.get(member.userId());
            boolean protectedMember = manager.equals(member.projectRole()) || manager.equals(rolesBefore.get(member.userId()))
                    || (account != null && access.roleCan(account.getRole(), Permission.MANAGE_PROJECTS));
            if (protectedMember && !access.canManageProjects()) {
                throw new ForbiddenException(
                        "Only managers and admins can restrict a Project Manager, a manager or an admin.");
            }
        }
    }

    /** True if someone becomes, stops being, or is removed as the Project Manager. */
    private static boolean touchesProjectManager(Map<String, String> rolesBefore, Map<String, String> rolesAfter) {
        String manager = ProjectRole.PROJECT_MANAGER.value();
        Set<String> people = new HashSet<>(rolesBefore.keySet());
        people.addAll(rolesAfter.keySet());
        return people.stream().anyMatch(userId -> {
            boolean wasManager = manager.equals(rolesBefore.get(userId));
            boolean isManager = manager.equals(rolesAfter.get(userId));
            return wasManager != isManager || (wasManager && !rolesAfter.containsKey(userId));
        });
    }

    /** The members in the request, checked: people of this workspace, each once, with a known role. */
    private List<ProjectMember> readMembers(ProjectMembersRequest request, List<ProjectMember> current) {
        List<String> currentMemberIds = current.stream().map(ProjectMember::userId).toList();
        Map<String, List<String>> currentRestrictions = restrictionsByUser(current);
        List<ProjectMembersRequest.Member> items = request.members() == null ? List.of()
                : request.members().stream().filter(Objects::nonNull).toList();
        FieldErrors errors = new FieldErrors();
        if (items.isEmpty()) {
            errors.add("members", "Add at least one team member.");
        }
        Map<String, User> known = users.findAllByIdAsMap(items.stream()
                .map(item -> Text.trimToNull(item.userId())).filter(Objects::nonNull).toList());
        Set<String> seen = new HashSet<>();
        List<ProjectMember> members = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            String userId = Text.trimToNull(items.get(i).userId());
            String role = Text.trimToNull(items.get(i).projectRole());
            List<String> restrictions = items.get(i).restrictions();
            User user = userId == null ? null : known.get(userId);
            if (user == null || (user.isRemoved() && !currentMemberIds.contains(userId))) {
                errors.add("members." + i + ".userId", "Choose people from this workspace.");
            } else if (!user.isActive() && !currentMemberIds.contains(userId)) {
                // Members who were deactivated stay (and keep their role) for when they come back.
                errors.add("members." + i + ".userId", user.getName()
                        + "’s account is deactivated. Reactivate it before adding them to a project.");
            } else if (!seen.add(userId)) {
                errors.add("members." + i + ".userId", user.getName() + " is listed twice.");
            }
            if (role != null && ProjectRole.fromValue(role).isEmpty()) {
                errors.add("members." + i + ".projectRole", "Choose a project role.");
            }
            if (restrictions == null) {
                restrictions = currentRestrictions.getOrDefault(userId, List.of()); // left out: unchanged
            } else if (restrictions.stream().anyMatch(key -> ProjectPermission.fromValue(key)
                    .filter(ProjectPermission::isRestrictable).isEmpty())) {
                errors.add("members." + i + ".restrictions", "Choose permissions this project gives.");
            }
            members.add(new ProjectMember(userId, role, restrictions));
        }
        errors.throwIfAny();
        return members;
    }

    /** Writes who joined, left, changed project role or restrictions to the audit log. */
    private void auditMembers(Project project, List<ProjectMember> before) {
        Map<String, String> rolesBefore = rolesByUser(before);
        Map<String, String> rolesAfter = rolesByUser(project.getMembers());
        Map<String, List<String>> restrictionsBefore = restrictionsByUser(before);
        Map<String, List<String>> restrictionsAfter = restrictionsByUser(project.getMembers());
        Set<String> people = new LinkedHashSet<>(rolesBefore.keySet());
        people.addAll(rolesAfter.keySet());
        Map<String, User> byId = users.findAllByIdAsMap(List.copyOf(people));
        for (String userId : people) {
            String name = byId.containsKey(userId) ? byId.get(userId).getName() : userId;
            if (!rolesBefore.containsKey(userId)) {
                audit.projectEvent("project.member_added", project.getId(),
                        "Added " + name + " to " + project.getName() + roleSuffix(rolesAfter.get(userId)));
            } else if (!rolesAfter.containsKey(userId)) {
                audit.projectEvent("project.member_removed", project.getId(),
                        "Removed " + name + " from " + project.getName());
            } else if (!Objects.equals(rolesBefore.get(userId), rolesAfter.get(userId))) {
                audit.projectEvent("project.role_changed", project.getId(), "Changed " + name + "’s role in "
                        + project.getName() + " from " + roleLabel(rolesBefore.get(userId)) + " to "
                        + roleLabel(rolesAfter.get(userId)));
            }
            List<String> restricted = restrictionsAfter.getOrDefault(userId, List.of());
            if (rolesAfter.containsKey(userId)
                    && !restricted.equals(restrictionsBefore.getOrDefault(userId, List.of()))) {
                audit.projectEvent("project.restrictions_changed", project.getId(), restricted.isEmpty()
                        ? "Lifted " + name + "’s restrictions in " + project.getName()
                        : "Restricted " + name + " in " + project.getName() + ": " + restrictionLabels(restricted));
            }
        }
    }

    /** "Assign tasks, Record deployments". */
    private static String restrictionLabels(List<String> keys) {
        return keys.stream()
                .map(key -> ProjectPermission.fromValue(key).map(ProjectPermission::label).orElse(key))
                .collect(Collectors.joining(", "));
    }

    /**
     * People taken off the project stop receiving its live updates, so they're told separately
     * to load their projects again (the project leaves their list).
     */
    private void announceRemovals(Project project, List<ProjectMember> before) {
        before.stream()
                .map(ProjectMember::userId)
                .filter(userId -> !project.hasMember(userId))
                .forEach(live::accessChanged);
    }

    /** userId -> restricted permission keys, in member order. */
    private static Map<String, List<String>> restrictionsByUser(List<ProjectMember> members) {
        Map<String, List<String>> restrictions = new LinkedHashMap<>();
        members.forEach(member -> restrictions.put(member.userId(), member.restrictions()));
        return restrictions;
    }

    /** userId -> project role (null for none), in member order. */
    private static Map<String, String> rolesByUser(List<ProjectMember> members) {
        Map<String, String> roles = new LinkedHashMap<>();
        members.forEach(member -> roles.put(member.userId(), member.projectRole()));
        return roles;
    }

    private static String roleLabel(String role) {
        return ProjectRole.fromValue(role).map(ProjectRole::label).orElse("no project role");
    }

    private static String roleSuffix(String role) {
        return role == null ? "" : " as " + roleLabel(role);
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
        project.setMeetingUrl(values.meetingUrl());
    }

    /** The IDs without repeats or nulls, in their original order. */
    private static List<String> distinct(List<String> ids) {
        if (ids == null) {
            return List.of();
        }
        return ids.stream().filter(Objects::nonNull).distinct().toList();
    }
}
