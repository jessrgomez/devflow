package com.devflow.chat;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * A project channel, shown as #name. A public channel is open to every project member; a private
 * one only to its members (channel_members), whatever their workspace role.
 *
 * The project group is the project's own public channel (one per project, made with the project):
 * Team Chat shows it under the project's name, and its members are the project's members.
 */
@Entity
@Table(name = "channels")
public class Channel {

    @Id
    private String id;

    @Column(name = "project_id")
    private String projectId;

    /** Lowercase, unique in the project. */
    private String name;

    private String description;

    @Column(name = "is_private")
    private boolean privateChannel;

    @Column(name = "is_project_group")
    private boolean projectGroup;

    @Column(name = "created_by_id")
    private String createdById;

    @Column(name = "created_at")
    private Instant createdAt;

    /** Only used by private channels. */
    @ElementCollection
    @CollectionTable(name = "channel_members", joinColumns = @JoinColumn(name = "channel_id"))
    @Column(name = "user_id")
    private Set<String> memberIds = new LinkedHashSet<>();

    protected Channel() {
    }

    Channel(String id, String projectId, String name, String description, String createdById, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.name = name;
        this.description = description;
        this.createdById = createdById;
        this.createdAt = createdAt;
    }

    static Channel privateChannel(String id, String projectId, String name, String description, String createdById,
            Instant createdAt, Collection<String> memberIds) {
        Channel channel = new Channel(id, projectId, name, description, createdById, createdAt);
        channel.privateChannel = true;
        channel.memberIds.addAll(memberIds);
        return channel;
    }

    /** The project's group: always public, so it follows the project's members. */
    static Channel projectGroup(String id, String projectId, String name, String description, String createdById,
            Instant createdAt) {
        Channel channel = new Channel(id, projectId, name, description, createdById, createdAt);
        channel.projectGroup = true;
        return channel;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public boolean isPrivate() {
        return privateChannel;
    }

    public boolean isProjectGroup() {
        return projectGroup;
    }

    public String getCreatedById() {
        return createdById;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /** The members of a private channel (empty for a public one). */
    public Set<String> getMemberIds() {
        return Set.copyOf(memberIds);
    }

    /** Public: everyone who can see the project. Private: its members only. */
    public boolean isOpenTo(String userId) {
        return !privateChannel || memberIds.contains(userId);
    }

    void setMemberIds(Collection<String> ids) {
        memberIds.clear();
        memberIds.addAll(ids);
    }
}
