package com.devflow.project;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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

    public List<String> getMemberIds() {
        return members.stream().map(ProjectMember::userId).toList();
    }

    public List<ProjectMember> getMembers() {
        return List.copyOf(members);
    }

    /** New members without a role; people who stay keep theirs. */
    public void setMemberIds(List<String> memberIds) {
        Map<String, String> roles = new HashMap<>();
        members.forEach(member -> roles.put(member.userId(), member.projectRole()));
        setMembers(memberIds.stream().map(id -> new ProjectMember(id, roles.get(id))).toList());
    }

    /** Replaces the whole list, so Hibernate rewrites the rows instead of shuffling positions. */
    public void setMembers(List<ProjectMember> members) {
        this.members = new ArrayList<>(members);
    }
}
