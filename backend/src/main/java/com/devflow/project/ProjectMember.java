package com.devflow.project;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** A row of project_members: who is on the project and their project role (a ProjectRole value, or null). */
@Embeddable
public record ProjectMember(
        @Column(name = "user_id") String userId,
        @Column(name = "project_role") String projectRole) {
}
