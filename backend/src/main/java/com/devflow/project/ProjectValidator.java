package com.devflow.project;

import com.devflow.common.FieldErrors;
import com.devflow.meeting.MeetingLinks;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The project form rules from src/utils/projectValidation.js, with the same
 * messages, plus what only the server can check (members must exist).
 */
final class ProjectValidator {

    static final int NAME_MIN = 3;
    static final int NAME_MAX = 60;
    static final int DESCRIPTION_MAX = 200;
    static final Pattern KEY_PATTERN = Pattern.compile("^[A-Z]{2,5}$");

    /** Each keeps white text above 4.5:1 contrast on the project badge. */
    static final Set<String> COLORS = Set.of("#0070b8", "#00706a", "#6e4bd8", "#b54708", "#c11574", "#344054");

    /** Trimmed form values. {@code key} is only checked for new projects; {@code meetingUrl} is null for none. */
    record Values(String name, String key, String description, String color, List<String> memberIds,
            String meetingUrl) {
    }

    /**
     * @param others        every other project (for the duplicate name and key checks)
     * @param knownUserIds  the members that exist as users
     */
    static FieldErrors validate(Values values, boolean isNew, List<Project> others, Set<String> knownUserIds) {
        FieldErrors errors = new FieldErrors();
        String name = values.name();

        if (name.isEmpty()) {
            errors.add("name", "Enter a project name.");
        } else if (name.length() < NAME_MIN) {
            errors.add("name", "Use at least " + NAME_MIN + " characters.");
        } else if (name.length() > NAME_MAX) {
            errors.add("name", "Keep the name under " + NAME_MAX + " characters.");
        } else if (others.stream().anyMatch(project -> lower(project.getName()).equals(lower(name)))) {
            errors.add("name", "Another project already uses this name.");
        }

        if (isNew) {
            String key = values.key();
            if (key.isEmpty()) {
                errors.add("key", "Enter a key.");
            } else if (!KEY_PATTERN.matcher(key).matches()) {
                errors.add("key", "Use 2 to 5 capital letters, like WEB or PAY.");
            } else if (others.stream().anyMatch(project -> project.getKey().equals(key))) {
                errors.add("key", key + " is already used by another project.");
            }
        }

        if (values.description().length() > DESCRIPTION_MAX) {
            errors.add("description", "Keep the description under " + DESCRIPTION_MAX + " characters.");
        }

        if (values.color() == null || !COLORS.contains(values.color())) {
            errors.add("color", "Choose a color.");
        }

        if (values.meetingUrl() != null) {
            String problem = MeetingLinks.check(values.meetingUrl());
            if (problem != null) {
                errors.add("meetingUrl", problem);
            }
        }

        if (values.memberIds().isEmpty()) {
            errors.add("memberIds", "Add at least one team member.");
        } else if (!knownUserIds.containsAll(values.memberIds())) {
            errors.add("memberIds", "Choose people from this workspace.");
        }

        return errors;
    }

    private static String lower(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    private ProjectValidator() {
    }
}
