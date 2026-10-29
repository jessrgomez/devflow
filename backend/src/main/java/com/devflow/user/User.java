package com.devflow.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Someone in the workspace. Read-only until Phase 7 adds accounts and sign-in. */
@Entity
@Table(name = "users")
public class User {

    @Id
    private String id;

    private String name;

    private String initials;

    private String email;

    private String title;

    @Column(name = "avatar_color")
    private String avatarColor;

    protected User() {
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getInitials() {
        return initials;
    }

    public String getEmail() {
        return email;
    }

    public String getTitle() {
        return title;
    }

    public String getAvatarColor() {
        return avatarColor;
    }
}
