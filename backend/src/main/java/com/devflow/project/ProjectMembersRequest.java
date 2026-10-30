package com.devflow.project;

import java.util.List;

/** PUT /api/projects/{projectId}/members: the whole member list, in order, each with a project role or null. */
public record ProjectMembersRequest(List<Member> members) {

    public record Member(String userId, String projectRole) {
    }
}
