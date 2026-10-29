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
import java.util.List;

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

    @ElementCollection
    @CollectionTable(name = "project_members", joinColumns = @JoinColumn(name = "project_id"))
    @OrderColumn(name = "position")
    @Column(name = "user_id")
    private List<String> memberIds = new ArrayList<>();

    protected Project() {
    }

    public Project(String id, String key) {
        this.id = id;
        this.key = key;
    }

    public boolean hasMember(String userId) {
        return memberIds.contains(userId);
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
        return List.copyOf(memberIds);
    }

    /** Replaces the whole list, so Hibernate rewrites the rows instead of shuffling positions. */
    public void setMemberIds(List<String> memberIds) {
        this.memberIds = new ArrayList<>(memberIds);
    }
}
