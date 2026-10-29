package com.devflow.chat;

import com.devflow.common.FieldErrors;
import java.util.List;
import java.util.regex.Pattern;

/** The "New channel" form rules from src/utils/channelValidation.js, with the same messages. */
final class ChannelValidator {

    static final int NAME_MIN = 2;
    static final int NAME_MAX = 30;
    static final int DESCRIPTION_MAX = 200;
    private static final Pattern NAME_PATTERN = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");

    /** Names used in chat URLs (/chat/WEB/tickets/WEB-142), so no channel can take them. */
    private static final List<String> RESERVED_NAMES = List.of("tickets");

    /** @param name and description are trimmed; existingNames are the project's channel names */
    static FieldErrors validate(String name, String description, List<String> existingNames) {
        FieldErrors errors = new FieldErrors();

        if (name.isEmpty()) {
            errors.add("name", "Enter a channel name.");
        } else if (name.length() < NAME_MIN || name.length() > NAME_MAX) {
            errors.add("name", "Use " + NAME_MIN + " to " + NAME_MAX + " characters.");
        } else if (!NAME_PATTERN.matcher(name).matches()) {
            errors.add("name", "Use lowercase letters and numbers, separated by single hyphens (like release-notes).");
        } else if (RESERVED_NAMES.contains(name)) {
            errors.add("name", "“" + name + "” is reserved. Choose another name.");
        } else if (existingNames.contains(name)) {
            errors.add("name", "#" + name + " already exists in this project.");
        }

        if (description.length() > DESCRIPTION_MAX) {
            errors.add("description", "Keep the description under " + DESCRIPTION_MAX + " characters.");
        }
        return errors;
    }

    private ChannelValidator() {
    }
}
