package com.devflow.release;

/** POST /api/projects/{projectId}/releases. targetDate is "YYYY-MM-DD" or null. */
public record ReleaseRequest(String version, String name, String description, String targetDate) {
}
