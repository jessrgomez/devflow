package com.devflow.project;

import com.devflow.auth.ProjectPermission;
import com.devflow.auth.ProjectPermissions;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Entity
@Table(name = "projects")
public class Project {

    @Id
    private String id;

    /** WEB, PAY... Every task key is built from it, so it never changes. */
    @Column(name = "project_key")
    private String key;

    private String name;

    private String description;

    private String color;

    /** The project's call link (Google Meet, Teams, Zoom or Jitsi; see MeetingLinks), or null. */
    @Column(name = "meeting_url")
    private String meetingUrl;

    /** In the project's order (the order people were added). */
    @ElementCollection
    @CollectionTable(name = "project_members", joinColumns = @JoinColumn(name = "project_id"))
    @OrderColumn(name = "position")
    private List<ProjectMember> members = new ArrayList<>();

    protected Project() {
    }

    public Project(String id, String key) {
        this.id = id;
        this.key = key;
    }

    public boolean hasMember(String userId) {
        return members.stream().anyMatch(member -> member.userId().equals(userId));
    }

    /** The member's project role, if they're on the project and have one. */
    public Optional<ProjectRole> roleOf(String userId) {
        return members.stream()
                .filter(member -> member.userId().equals(userId))
                .findFirst()
                .flatMap(member -> ProjectRole.fromValue(member.projectRole()));
    }

    /** The project permissions restricted for this member here (none for non-members). */
    public Set<ProjectPermission> restrictionsOf(String userId) {
        Set<ProjectPermission> restrictions = EnumSet.noneOf(ProjectPermission.class);
        members.stream()
                .filter(member -> member.userId().equals(userId))
                .findFirst()
                .ifPresent(member -> member.restrictions().forEach(key ->
                        ProjectPermission.fromValue(key).ifPresent(restrictions::add)));
        return restrictions;
    }

    /** The signed-in person's place in this project, for ProjectPermissions. */
    public ProjectPermissions.Membership membershipOf(String userId) {
        if (!hasMember(userId)) {
            return ProjectPermissions.Membership.none();
        }
        return ProjectPermissions.Membership.of(roleOf(userId).orElse(null), restrictionsOf(userId));
    }

    public String getId() {
        return id;
    }

    public String getKey() {
        return key;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getColor() {
        return color;
    }

    public void setColor(String color) {
        this.color = color;
    }

    public String getMeetingUrl() {
        return meetingUrl;
    }

    public void setMeetingUrl(String meetingUrl) {
        this.meetingUrl = meetingUrl;
    }

    public List<String> getMemberIds() {
        return members.stream().map(ProjectMember::userId).toList();
    }

    public List<ProjectMember> getMembers() {
        return List.copyOf(members);
    }

    /** New members without a role or restrictions; people who stay keep theirs. */
    public void setMemberIds(List<String> memberIds) {
        Map<String, ProjectMember> current = new HashMap<>();
        members.forEach(member -> current.put(member.userId(), member));
        setMembers(memberIds.stream()
                .map(id -> current.getOrDefault(id, new ProjectMember(id, null)))
                .toList());
    }

    /** Replaces the whole list, so Hibernate rewrites the rows instead of shuffling positions. */
    public void setMembers(List<ProjectMember> members) {
        this.members = new ArrayList<>(members);
    }
}
