package com.devflow.project;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** memberRoles: { userId: projectRole } for the members who have a project role, in member order. */
public record ProjectResponse(String id, String key, String name, String description, String color,
        List<String> memberIds, Map<String, String> memberRoles) {

    public static ProjectResponse from(Project project) {
        Map<String, String> roles = new LinkedHashMap<>();
        project.getMembers().stream()
                .filter(member -> member.projectRole() != null)
                .forEach(member -> roles.put(member.userId(), member.projectRole()));
        return new ProjectResponse(project.getId(), project.getKey(), project.getName(), project.getDescription(),
                project.getColor(), project.getMemberIds(), roles);
    }
}
