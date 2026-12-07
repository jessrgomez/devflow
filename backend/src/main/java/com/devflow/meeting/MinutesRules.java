package com.devflow.meeting;

import com.devflow.common.FieldErrors;
import com.devflow.common.Ids;
import com.devflow.meeting.MinutesContent.ActionItem;
import com.devflow.meeting.MinutesContent.AgendaEntry;
import com.devflow.project.Project;
import com.devflow.task.TaskMeta;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.regex.Pattern;

/**
 * What minutes may contain (src/utils/meetingMinutes.js has the same limits and messages): the content
 * as sent is trimmed, blank list entries are dropped, and every field is checked; the date, time zone
 * and kind of meeting are always the meeting's own. Errors name the field ("actionItems.2.title").
 */
final class MinutesRules {

    static final List<String> STATUSES = List.of("draft", "published", "revised", "archived");
    static final List<String> ITEM_STATUSES = List.of("open", "in_progress", "done", "cancelled");

    static final int TITLE_MAX = 120;
    static final int TEXT_MAX = 4000;
    static final int ENTRY_MAX = 1000;
    static final int LIST_MAX = 50;
    static final int AGENDA_MAX = 30;
    static final int AGENDA_NOTES_MAX = 2000;
    static final int ITEMS_MAX = 50;
    static final int ITEM_TITLE_MAX = 200;
    static final int ITEM_DESCRIPTION_MAX = 2000;
    static final int ATTENDEES_MAX = 200;
    static final int NOTE_MAX = 500;

    private static final Pattern ITEM_ID = Pattern.compile("ai-[0-9a-f-]{8,36}");

    private MinutesRules() {
    }

    /**
     * The content to keep, or 400 with every problem. taskCheck validates a linked task (the meeting's
     * project, one the user can see) and returns its id; it throws for one that isn't allowed.
     */
    static MinutesContent normalize(MinutesContent in, Meeting meeting, Project project, LocalDate date,
            BiFunction<String, String, String> taskCheck) {
        return normalize(in, meeting, project, date, taskCheck, Set.of(), Set.of());
    }

    /**
     * As above, for minutes that already have content (a draft, a published version): knownItemIds are
     * their action items' ids (the only client ids kept: an item keeps its progress), and knownPeople
     * the people they already name (still accepted after leaving the project, so the record can stay as
     * it was). taskCheck returns null to drop a link (a task that no longer exists).
     */
    static MinutesContent normalize(MinutesContent in, Meeting meeting, Project project, LocalDate date,
            BiFunction<String, String, String> taskCheck, Set<String> knownItemIds, Set<String> knownPeople) {
        MinutesContent content = in == null ? empty() : in;
        FieldErrors errors = new FieldErrors();
        // Far too many entries are refused before any is looked at.
        if (content.attendeeIds().size() > 2 * ATTENDEES_MAX || content.agenda().size() > 2 * AGENDA_MAX
                || content.discussion().size() > 2 * LIST_MAX || content.observations().size() > 2 * LIST_MAX
                || content.decisions().size() > 2 * LIST_MAX || content.actionItems().size() > 2 * ITEMS_MAX) {
            throw com.devflow.common.ValidationException.of("content", "These minutes have too many entries.");
        }
        Set<String> members = new HashSet<>(project.getMemberIds());
        members.addAll(knownPeople);

        String title = trim(content.title()).replace('\n', ' ').replace('\t', ' ');
        if (title.isEmpty()) {
            errors.add("title", "Give the minutes a title.");
        } else if (title.length() > TITLE_MAX) {
            errors.add("title", "Keep the title under " + TITLE_MAX + " characters.");
        }
        String start = time(content.startTime(), "startTime", errors);
        String end = time(content.endTime(), "endTime", errors);
        if (start != null && end != null && LocalTime.parse(end).isBefore(LocalTime.parse(start))) {
            errors.add("endTime", "The meeting can’t end before it starts.");
        }
        String organizer = trimToNull(content.organizerId());
        if (organizer != null && !members.contains(organizer) && !organizer.equals(meeting.getCreatedBy())) {
            errors.add("organizerId", "Choose someone on this project.");
        }

        Set<String> attendees = new LinkedHashSet<>();
        for (String id : list(content.attendeeIds())) {
            if (!members.contains(id)) {
                errors.add("attendeeIds", "Attendees must be on this project.");
            } else {
                attendees.add(id);
            }
        }
        if (attendees.size() > ATTENDEES_MAX) {
            errors.add("attendeeIds", "Choose at most " + ATTENDEES_MAX + " attendees.");
        }

        String objectives = text(content.objectives(), "objectives", TEXT_MAX, errors);
        List<AgendaEntry> agenda = new ArrayList<>();
        List<AgendaEntry> agendaIn = content.agenda() == null ? List.of() : content.agenda();
        for (int i = 0; i < agendaIn.size(); i++) {
            AgendaEntry entry = agendaIn.get(i);
            if (entry == null) {
                continue;
            }
            String topic = trim(entry.title());
            String notes = trim(entry.notes());
            if (topic.isEmpty() && notes.isEmpty()) {
                continue;
            }
            if (topic.isEmpty()) {
                errors.add("agenda." + i + ".title", "Give this topic a title, or remove it.");
            } else if (topic.length() > TITLE_MAX) {
                errors.add("agenda." + i + ".title", "Keep a topic under " + TITLE_MAX + " characters.");
            }
            if (notes.length() > AGENDA_NOTES_MAX) {
                errors.add("agenda." + i + ".notes", "Keep a topic's notes under " + AGENDA_NOTES_MAX + " characters.");
            }
            agenda.add(new AgendaEntry(topic, notes));
        }
        if (agenda.size() > AGENDA_MAX) {
            errors.add("agenda", "Keep the agenda to " + AGENDA_MAX + " topics.");
        }
        List<String> discussion = entries(content.discussion(), "discussion", errors);
        List<String> observations = entries(content.observations(), "observations", errors);
        List<String> decisions = entries(content.decisions(), "decisions", errors);

        List<ActionItem> items = new ArrayList<>();
        Set<String> itemIds = new HashSet<>();
        List<ActionItem> itemsIn = content.actionItems() == null ? List.of() : content.actionItems();
        for (int i = 0; i < itemsIn.size(); i++) {
            ActionItem item = itemsIn.get(i);
            if (item == null) {
                continue;
            }
            String field = "actionItems." + i + ".";
            String itemTitle = trim(item.title());
            String description = trim(item.description());
            if (itemTitle.isEmpty() && description.isEmpty() && item.ownerId() == null && item.taskId() == null) {
                continue;
            }
            if (itemTitle.isEmpty()) {
                errors.add(field + "title", "Say what needs doing.");
            } else if (itemTitle.length() > ITEM_TITLE_MAX) {
                errors.add(field + "title", "Keep it under " + ITEM_TITLE_MAX + " characters.");
            }
            if (description.length() > ITEM_DESCRIPTION_MAX) {
                errors.add(field + "description", "Keep the description under " + ITEM_DESCRIPTION_MAX + " characters.");
            }
            String owner = trimToNull(item.ownerId());
            if (owner != null && !members.contains(owner)) {
                errors.add(field + "ownerId", "Choose someone on this project.");
            }
            String priority = Objects.requireNonNullElse(trimToNull(item.priority()), "medium");
            if (!TaskMeta.PRIORITIES.contains(priority)) {
                errors.add(field + "priority", "Choose a priority.");
            }
            String status = Objects.requireNonNullElse(trimToNull(item.status()), "open");
            if (!ITEM_STATUSES.contains(status)) {
                errors.add(field + "status", "Choose a status.");
            }
            String taskId = trimToNull(item.taskId());
            if (taskId != null) {
                try {
                    taskId = taskCheck.apply(taskId, field + "taskId");
                } catch (com.devflow.common.ValidationException ex) {
                    // Reported with the other problems (a task they can't see stays a 404).
                    ex.errors().forEach(errors::add);
                }
            }
            if (item.dueDate() != null && (item.dueDate().getYear() < 2000 || item.dueDate().getYear() > 2100)) {
                errors.add(field + "dueDate", "Choose a due date between 2000 and 2100.");
            }
            String id = trimToNull(item.id());
            if (id == null || !ITEM_ID.matcher(id).matches() || !knownItemIds.contains(id) || !itemIds.add(id)) {
                id = Ids.newId("ai");
                itemIds.add(id);
            }
            items.add(new ActionItem(id, itemTitle, description, owner, priority, item.dueDate(), status, taskId));
        }
        if (items.size() > ITEMS_MAX) {
            errors.add("actionItems", "Keep it to " + ITEMS_MAX + " action items.");
        }

        String nextTime = time(content.nextMeetingTime(), "nextMeetingTime", errors);
        String nextNote = text(content.nextMeetingNote(), "nextMeetingNote", NOTE_MAX, errors);
        if (content.nextMeetingDate() != null && content.nextMeetingDate().isBefore(date)) {
            errors.add("nextMeetingDate", "The next meeting can’t be before this one.");
        } else if (content.nextMeetingDate() != null && content.nextMeetingDate().getYear() > 2100) {
            errors.add("nextMeetingDate", "Choose a date before 2100.");
        }
        errors.throwIfAny();
        return new MinutesContent(title, date, start, end, meeting.getTimeZone(), organizer, meeting.getMeetingType(),
                List.copyOf(attendees), objectives, List.copyOf(agenda), discussion, observations, decisions,
                List.copyOf(items), content.nextMeetingDate(), nextTime, nextNote);
    }

    private static MinutesContent empty() {
        return new MinutesContent(null, null, null, null, null, null, null, List.of(), null, List.of(), List.of(),
                List.of(), List.of(), List.of(), null, null, null);
    }

    /** "09:30" (or null when blank); 400 otherwise. */
    private static String time(String value, String field, FieldErrors errors) {
        String text = trimToNull(value);
        if (text == null) {
            return null;
        }
        try {
            return LocalTime.parse(text).withSecond(0).withNano(0).toString();
        } catch (DateTimeParseException ex) {
            errors.add(field, "Enter a time like 09:30.");
            return null;
        }
    }

    private static String text(String value, String field, int max, FieldErrors errors) {
        String text = trim(value);
        if (text.length() > max) {
            errors.add(field, "Keep this under " + max + " characters.");
        }
        return text;
    }

    /** The non-blank entries of a list, each checked. */
    private static List<String> entries(List<String> values, String field, FieldErrors errors) {
        List<String> result = new ArrayList<>();
        List<String> in = values == null ? List.of() : values;
        for (int i = 0; i < in.size(); i++) {
            String text = trim(in.get(i));
            if (text.isEmpty()) {
                continue;
            }
            if (text.length() > ENTRY_MAX) {
                errors.add(field + "." + i, "Keep each entry under " + ENTRY_MAX + " characters.");
            }
            result.add(text);
        }
        if (result.size() > LIST_MAX) {
            errors.add(field, "Keep this list to " + LIST_MAX + " entries.");
        }
        return List.copyOf(result);
    }

    private static List<String> list(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().map(MinutesRules::trimToNull).filter(Objects::nonNull).toList();
    }

    /** Trimmed, with line breaks normalised and other control characters removed. */
    static String trim(String value) {
        if (value == null) {
            return "";
        }
        String text = value.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder clean = new StringBuilder(text.length());
        text.codePoints().filter(c -> c == '\n' || c == '\t' || !Character.isISOControl(c)).forEach(clean::appendCodePoint);
        return clean.toString().strip();
    }

    private static String trimToNull(String value) {
        String text = trim(value);
        return text.isEmpty() ? null : text;
    }
}
