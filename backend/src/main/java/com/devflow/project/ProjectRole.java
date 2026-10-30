package com.devflow.project;

import java.util.Arrays;
import java.util.Optional;

/**
 * What someone does in one project, stored in project_members.project_role as the lowercase
 * value. It sits beside the system role (users.role) and never replaces it: a viewer stays
 * read-only and a deactivated account stays signed out, whatever their project role.
 * Labels are in src/constants/roles.js (PROJECT_ROLES).
 */
public enum ProjectRole {

    PROJECT_MANAGER("project_manager", "Project Manager"),
    TEAM_LEAD("team_lead", "Team Lead"),
    TECH_LEAD("tech_lead", "Tech Lead"),
    FRONTEND_DEVELOPER("frontend_developer", "Frontend Developer"),
    BACKEND_DEVELOPER("backend_developer", "Backend Developer"),
    UI_UX_DESIGNER("ui_ux_designer", "UI/UX Designer"),
    QA_ENGINEER("qa_engineer", "QA Engineer");

    private final String value;
    private final String label;

    ProjectRole(String value, String label) {
        this.value = value;
        this.label = label;
    }

    public String value() {
        return value;
    }

    public String label() {
        return label;
    }

    /** The Project Manager and Team Lead can change the project's members and their roles. */
    public boolean managesMembers() {
        return this == PROJECT_MANAGER || this == TEAM_LEAD;
    }

    public static Optional<ProjectRole> fromValue(String value) {
        return Arrays.stream(values()).filter(role -> role.value.equals(value)).findFirst();
    }
}
