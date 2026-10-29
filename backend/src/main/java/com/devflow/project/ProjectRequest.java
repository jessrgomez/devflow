package com.devflow.project;

import java.util.List;

/** POST /api/projects body (projectValidation.toProjectPayload). */
public record ProjectRequest(String name, String key, String description, String color, List<String> memberIds) {
}
