package com.devflow.project;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embeddable;
import java.util.List;

/**
 * A row of project_members: who is on the project, their project role (a ProjectRole value, or
 * null) and the project permission keys restricted for them here (none: an empty list).
 */
@Embeddable
public record ProjectMember(
        @Column(name = "user_id") String userId,
        @Column(name = "project_role") String projectRole,
        @Column(name = "restrictions") @Convert(converter = RestrictionsConverter.class) List<String> restrictions) {

    public ProjectMember {
        restrictions = restrictions == null ? List.of() : restrictions.stream().sorted().distinct().toList();
    }

    public ProjectMember(String userId, String projectRole) {
        this(userId, projectRole, List.of());
    }
}
