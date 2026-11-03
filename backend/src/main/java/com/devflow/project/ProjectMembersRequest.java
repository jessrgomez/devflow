package com.devflow.project;

import java.util.List;

/**
 * PUT /api/projects/{projectId}/members: the whole member list, in order, each with a project role
 * or null, and the project permission keys restricted for them (null: keep what they have).
 */
public record ProjectMembersRequest(List<Member> members) {

    public record Member(String userId, String projectRole, List<String> restrictions) {

        public Member(String userId, String projectRole) {
            this(userId, projectRole, null);
        }
    }
}
