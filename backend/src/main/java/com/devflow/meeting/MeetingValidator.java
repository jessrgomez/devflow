package com.devflow.meeting;

import com.devflow.common.FieldErrors;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The meeting form rules from src/utils/meetingValidation.js, with the same messages, plus what
 * only the server can check (the people invited are on the project).
 */
final class MeetingValidator {

    static final int TITLE_MIN = 3;
    static final int TITLE_MAX = 80;
    static final int AGENDA_MAX = 2000;
    static final int DURATION_MIN = 5;
    static final int DURATION_MAX = 480;
    /** Region names only (Asia/Manila, America/Argentina/Buenos_Aires) or UTC, not offsets like +08:00. */
    private static final Pattern ZONE = Pattern.compile("^(?:UTC|[A-Za-z]+(?:/[A-Za-z0-9_+-]+){1,2})$");

    /**
     * Trimmed form values. {@code startsAt} and {@code timeZone} are null when missing or invalid
     * (the raw text decides the message); {@code url} is null for the project's link.
     */
    record Values(String title, String agenda, Instant startsAt, String timeZone, int durationMinutes, String repeat,
            boolean allMembers, List<String> attendeeIds, String url) {
    }

    /**
     * @param startsAtText  the start as sent (for its message)
     * @param timeChanged   a new meeting, or its start, time zone or repeat changed: it can't be in the past
     * @param now           for that check
     * @param memberIds     the project's members (the people who can be invited)
     */
    static FieldErrors validate(Values values, String startsAtText, boolean timeChanged, Instant now,
            List<String> memberIds) {
        FieldErrors errors = new FieldErrors();
        String title = values.title();
        if (title.isEmpty()) {
            errors.add("title", "Enter a title.");
        } else if (title.length() < TITLE_MIN) {
            errors.add("title", "Use at least " + TITLE_MIN + " characters.");
        } else if (title.length() > TITLE_MAX) {
            errors.add("title", "Keep the title under " + TITLE_MAX + " characters.");
        }

        if (values.agenda().length() > AGENDA_MAX) {
            errors.add("agenda", "Keep the agenda under " + AGENDA_MAX + " characters.");
        }

        if (values.timeZone() == null) {
            errors.add("timeZone", "Choose a time zone.");
        }
        if (values.startsAt() == null) {
            errors.add("startsAt", startsAtText == null || startsAtText.isBlank() ? "Choose a date and time."
                    : "Enter a valid date and time.");
        } else if (timeChanged && values.startsAt().isBefore(now)) {
            errors.add("startsAt", "Choose a time that hasn’t passed.");
        }

        if (values.durationMinutes() < DURATION_MIN || values.durationMinutes() > DURATION_MAX) {
            errors.add("durationMinutes", "Choose a length between 5 minutes and 8 hours.");
        }

        MeetingOccurrences.Repeat repeat = MeetingOccurrences.Repeat.fromValue(values.repeat()).orElse(null);
        if (repeat == null) {
            errors.add("repeat", "Choose how often it repeats.");
        } else if (repeat == MeetingOccurrences.Repeat.WEEKDAYS && values.startsAt() != null
                && values.timeZone() != null && !MeetingOccurrences.isWeekday(
                        LocalDate.ofInstant(values.startsAt(), ZoneId.of(values.timeZone())))) {
            errors.add("startsAt", "A weekday meeting starts on a weekday.");
        }

        if (!values.allMembers()) {
            if (values.attendeeIds().isEmpty()) {
                errors.add("attendeeIds", "Choose who’s invited.");
            } else if (!memberIds.containsAll(values.attendeeIds())) {
                errors.add("attendeeIds", "Choose people from this project.");
            }
        }

        if (values.url() != null) {
            String problem = MeetingLinks.check(values.url());
            if (problem != null) {
                errors.add("url", problem);
            }
        }
        return errors;
    }

    /** The instant, or null when missing or not an ISO instant. */
    static Instant parseInstant(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(text.trim());
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    /** The time zone name, or null when it isn't a known region (or UTC). */
    static String parseZone(String text) {
        if (text == null || !ZONE.matcher(text.trim()).matches()) {
            return null;
        }
        try {
            return ZoneId.of(text.trim()).getId();
        } catch (DateTimeException ex) {
            return null;
        }
    }

    private MeetingValidator() {
    }
}
