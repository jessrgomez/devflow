package com.devflow.project;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * memberRoles: { userId: projectRole } for the members who have a project role, in member order.
 * memberRestrictions: { userId: [permission keys] } for the members with restrictions.
 * meetingUrl: the project's call link, or null.
 */
public record ProjectResponse(String id, String key, String name, String description, String color,
        List<String> memberIds, Map<String, String> memberRoles, Map<String, List<String>> memberRestrictions,
        String meetingUrl) {

    public static ProjectResponse from(Project project) {
        Map<String, String> roles = new LinkedHashMap<>();
        project.getMembers().stream()
                .filter(member -> member.projectRole() != null)
                .forEach(member -> roles.put(member.userId(), member.projectRole()));
        Map<String, List<String>> restrictions = new LinkedHashMap<>();
        project.getMembers().stream()
                .filter(member -> !member.restrictions().isEmpty())
                .forEach(member -> restrictions.put(member.userId(), member.restrictions()));
        return new ProjectResponse(project.getId(), project.getKey(), project.getName(), project.getDescription(),
                project.getColor(), project.getMemberIds(), roles, restrictions, project.getMeetingUrl());
    }
}
