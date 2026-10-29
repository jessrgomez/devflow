package com.devflow.release;

import com.devflow.common.FieldErrors;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.Locale;
import java.util.regex.Pattern;

/** The release form rules from src/utils/releaseValidation.js, with the same messages. */
final class ReleaseValidator {

    static final int VERSION_MAX = 30;
    static final int NAME_MAX = 80;
    static final int DESCRIPTION_MAX = 2000;
    /** 2.14.0, v2.14.0, 2026.10, 3.0.0-rc.1 ... */
    static final Pattern VERSION_PATTERN = Pattern.compile("^[0-9A-Za-z][0-9A-Za-z.+_-]*$");

    /** Trimmed form values. targetDate is "YYYY-MM-DD" or null. */
    record Values(String version, String name, String description, String targetDate) {
    }

    private ReleaseValidator() {
    }

    /** @param otherVersions the project's other release versions (for the duplicate check) */
    static FieldErrors validate(Values values, Collection<String> otherVersions) {
        FieldErrors errors = new FieldErrors();
        String version = values.version();
        if (version.isEmpty()) {
            errors.add("version", "Enter a version.");
        } else if (version.length() > VERSION_MAX) {
            errors.add("version", "Keep the version under " + VERSION_MAX + " characters.");
        } else if (!VERSION_PATTERN.matcher(version).matches()) {
            errors.add("version", "Use letters, digits, dots and dashes, like 2.14.0.");
        } else if (otherVersions.stream().anyMatch(other -> normalize(other).equals(normalize(version)))) {
            errors.add("version", "This project already has a release " + version + ".");
        }
        if (values.name().length() > NAME_MAX) {
            errors.add("name", "Keep the name under " + NAME_MAX + " characters.");
        }
        if (values.description().length() > DESCRIPTION_MAX) {
            errors.add("description", "Keep the notes under " + DESCRIPTION_MAX + " characters.");
        }
        if (values.targetDate() != null && parseDate(values.targetDate()) == null) {
            errors.add("targetDate", "Enter a valid date.");
        }
        return errors;
    }

    /** "V2.14.0" and "2.14.0" are the same release (CI often tags with a leading v). */
    static String normalize(String version) {
        String lower = version.trim().toLowerCase(Locale.ROOT);
        return lower.matches("v\\d.*") ? lower.substring(1) : lower;
    }

    private static LocalDate parseDate(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
