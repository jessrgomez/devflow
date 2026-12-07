package com.devflow.meeting;

import com.devflow.common.FieldErrors;
import com.devflow.common.Text;
import com.devflow.common.ValidationException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The meeting form rules from src/utils/meetingValidation.js, with the same messages, plus what
 * only the server can check (the people invited are on the project). Agenda item errors use keys
 * like "agendaItems.0.title", so each input shows its own message.
 */
final class MeetingValidator {

    static final int TITLE_MIN = 3;
    static final int TITLE_MAX = 80;
    /** The free-text agenda field, shown as the meeting's "Description". */
    static final int AGENDA_MAX = 2000;
    static final int AGENDA_ITEMS_MAX = 20;
    static final int ITEM_TITLE_MAX = 120;
    static final int ITEM_DESCRIPTION_MAX = 1000;
    static final int ITEM_MINUTES_MIN = 1;
    static final int ITEM_MINUTES_MAX = 480;
    static final int DURATION_MIN = 5;
    static final int DURATION_MAX = 480;
    /** Region names only (Asia/Manila, America/Argentina/Buenos_Aires) or UTC, not offsets like +08:00. */
    private static final Pattern ZONE = Pattern.compile("^(?:UTC|[A-Za-z]+(?:/[A-Za-z0-9_+-]+){1,2})$");

    /**
     * Trimmed form values. {@code startsAt} and {@code timeZone} are null when missing or invalid
     * (the raw text decides the message); {@code url} is null for the project's link.
     */
    record Values(String title, String agenda, Instant startsAt, String timeZone, int durationMinutes, String repeat,
            boolean allMembers, List<String> attendeeIds, String url, List<AgendaInput> agendaItems,
            String meetingType, String sprintId) {
    }

    /**
     * One agenda item as sent, trimmed. {@code durationMinutes} is null when not given;
     * {@code durationValid} is false when something other than a whole number was sent for it.
     */
    record AgendaInput(String title, String description, Integer durationMinutes, boolean durationValid) {

        static AgendaInput of(AgendaItem item) {
            return new AgendaInput(item.title(), item.description(), item.durationMinutes(), true);
        }
    }

    /**
     * The agenda items from the request body, in order (none when null). More than 20 is refused at
     * once, before any item is read, so an oversized list costs little.
     */
    static List<AgendaInput> agendaInputs(List<Map<String, Object>> items) {
        if (items == null) {
            return List.of();
        }
        if (items.size() > AGENDA_ITEMS_MAX) {
            throw ValidationException.of("agendaItems", "An agenda can have up to " + AGENDA_ITEMS_MAX + " items.");
        }
        return items.stream().map(MeetingValidator::agendaInput).toList();
    }

    /** One agenda item from the request body; 400 when it isn't { title, description, durationMinutes }. */
    static AgendaInput agendaInput(Map<String, Object> item) {
        if (item == null) {
            throw wrongAgendaType();
        }
        Object title = item.get("title");
        Object description = item.get("description");
        if ((title != null && !(title instanceof String)) || (description != null && !(description instanceof String))) {
            throw wrongAgendaType();
        }
        Object minutes = item.get("durationMinutes");
        Integer duration = null;
        boolean durationValid = true;
        if (minutes instanceof Number number && Double.isFinite(number.doubleValue())
                && number.doubleValue() == Math.rint(number.doubleValue())) {
            // A whole number too big for an int is still out of range, and says so (as the form does).
            duration = Math.abs(number.doubleValue()) <= Integer.MAX_VALUE ? number.intValue() : Integer.MAX_VALUE;
        } else if (minutes != null) {
            durationValid = false;
        }
        return new AgendaInput(Text.trim((String) title), Text.trim((String) description), duration, durationValid);
    }

    private static ValidationException wrongAgendaType() {
        return ValidationException.of("agendaItems", "This value has the wrong type.");
    }

    /**
     * @param startsAtText  the start as sent (for its message)
     * @param timeChanged   a new meeting, or its start, time zone or repeat changed: it can't be in the past
     * @param now           for that check
     * @param memberIds     the project's members (the people who can be invited)
     * @param sprintIds     the project's sprints (the ones a Sprint Review can be about)
     */
    static FieldErrors validate(Values values, String startsAtText, boolean timeChanged, Instant now,
            List<String> memberIds, List<String> sprintIds) {
        FieldErrors errors = new FieldErrors();
        if (!MeetingTypes.isValid(values.meetingType())) {
            errors.add("meetingType", "Choose the kind of meeting.");
        } else if (MeetingTypes.SPRINT_REVIEW.equals(values.meetingType())) {
            if (values.sprintId() == null) {
                errors.add("sprintId", sprintIds.isEmpty()
                        ? "This project has no sprints yet, so there’s no sprint to review."
                        : "Choose the sprint to review.");
            } else if (!sprintIds.contains(values.sprintId())) {
                errors.add("sprintId", "Choose a sprint of this project.");
            }
        }
        String title = values.title();
        if (title.isEmpty()) {
            errors.add("title", "Enter a title.");
        } else if (title.length() < TITLE_MIN) {
            errors.add("title", "Use at least " + TITLE_MIN + " characters.");
        } else if (title.length() > TITLE_MAX) {
            errors.add("title", "Keep the title under " + TITLE_MAX + " characters.");
        }

        if (values.agenda().length() > AGENDA_MAX) {
            errors.add("agenda", "Keep the description under " + AGENDA_MAX + " characters.");
        }

        validateAgenda(errors, values.agendaItems());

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

    /** No agenda is fine; each item needs a title, and its minutes (if any) are 1 to 480. */
    private static void validateAgenda(FieldErrors errors, List<AgendaInput> items) {
        if (items.size() > AGENDA_ITEMS_MAX) {
            errors.add("agendaItems", "An agenda can have up to " + AGENDA_ITEMS_MAX + " items.");
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            AgendaInput item = items.get(i);
            String prefix = "agendaItems." + i + ".";
            if (item.title().isEmpty()) {
                errors.add(prefix + "title", "Enter a title for this item.");
            } else if (item.title().length() > ITEM_TITLE_MAX) {
                errors.add(prefix + "title", "Keep the title under " + ITEM_TITLE_MAX + " characters.");
            }
            if (item.description().length() > ITEM_DESCRIPTION_MAX) {
                errors.add(prefix + "description", "Keep the details under " + ITEM_DESCRIPTION_MAX + " characters.");
            }
            if (!item.durationValid()) {
                errors.add(prefix + "durationMinutes", "Enter whole minutes, like 10.");
            } else if (item.durationMinutes() != null && (item.durationMinutes() < ITEM_MINUTES_MIN
                    || item.durationMinutes() > ITEM_MINUTES_MAX)) {
                errors.add(prefix + "durationMinutes", "Use between 1 and 480 minutes.");
            }
        }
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
