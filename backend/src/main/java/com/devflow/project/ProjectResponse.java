package com.devflow.project;

import java.util.List;

public record ProjectResponse(String id, String key, String name, String description, String color,
        List<String> memberIds) {

    public static ProjectResponse from(Project project) {
        return new ProjectResponse(project.getId(), project.getKey(), project.getName(), project.getDescription(),
                project.getColor(), project.getMemberIds());
    }
}
