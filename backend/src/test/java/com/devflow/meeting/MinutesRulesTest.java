package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devflow.common.ValidationException;
import com.devflow.meeting.MinutesContent.ActionItem;
import com.devflow.meeting.MinutesContent.AgendaEntry;
import com.devflow.project.Project;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/** What minutes may contain: trimmed, blank entries dropped, the meeting's own date, zone and kind. */
class MinutesRulesTest {

    private static final LocalDate DAY = LocalDate.parse("2026-12-03");

    private static Meeting meeting() {
        Meeting meeting = new Meeting("mtg-test", "p-web", "u-4", Instant.parse("2026-10-30T08:00:00Z"));
        meeting.apply(new MeetingValidator.Values("Sprint review prep", "", Instant.parse("2026-11-05T13:00:00Z"),
                "Europe/Berlin", 45, "weekly", true, List.of(), null, List.of(), MeetingTypes.BUG_REVIEW, null),
                Instant.parse("2026-10-30T08:00:00Z"));
        return meeting;
    }

    private static Project project() {
        Project project = Mockito.mock(Project.class);
        Mockito.when(project.getMemberIds()).thenReturn(List.of("u-1", "u-2", "u-3", "u-4"));
        return project;
    }

    private static MinutesContent content(List<String> attendees, List<ActionItem> items, String start, String end) {
        return new MinutesContent("  Sprint review prep  ", LocalDate.parse("1999-01-01"), start, end, "UTC", "u-4",
                "general", attendees, " Agree the release \r\n scope ",
                Arrays.asList(new AgendaEntry("Review", "  notes "), new AgendaEntry(" ", " "), null),
                Arrays.asList("  first point ", "", null, "second"), List.of(), List.of("Ship on Monday"), items,
                null, null, "");
    }

    private static MinutesContent normalize(MinutesContent content) {
        return MinutesRules.normalize(content, meeting(), project(), DAY, (taskId, field) -> {
            if (!taskId.equals("t-142")) {
                throw ValidationException.of(field, "Choose work from Customer Portal only.");
            }
            return taskId;
        });
    }

    @Test
    void contentIsCleanedAndTheMeetingsOwnFactsWin() {
        MinutesContent clean = normalize(content(List.of("u-1", "u-1", "u-2"), List.of(
                new ActionItem("forged id", " Write the test ", "", "u-3", null, null, null, "t-142"),
                new ActionItem(null, " ", "", null, null, null, null, null)), "14:00", "14:45:30"));
        assertThat(clean.title()).isEqualTo("Sprint review prep");
        assertThat(clean.date()).isEqualTo(DAY);
        assertThat(clean.timeZone()).isEqualTo("Europe/Berlin");
        assertThat(clean.meetingType()).isEqualTo(MeetingTypes.BUG_REVIEW);
        assertThat(clean.endTime()).isEqualTo("14:45");
        assertThat(clean.attendeeIds()).containsExactly("u-1", "u-2");
        assertThat(clean.objectives()).isEqualTo("Agree the release \n scope");
        assertThat(clean.agenda()).containsExactly(new AgendaEntry("Review", "notes"));
        assertThat(clean.discussion()).containsExactly("first point", "second");
        assertThat(clean.actionItems()).hasSize(1);
        ActionItem item = clean.actionItems().get(0);
        assertThat(item.title()).isEqualTo("Write the test");
        assertThat(item.priority()).isEqualTo("medium");
        assertThat(item.status()).isEqualTo("open");
        assertThat(item.id()).startsWith("ai-").isNotEqualTo("forged id");
        // An id these minutes already have is kept (the item keeps its progress); any other is replaced.
        MinutesContent again = MinutesRules.normalize(content(List.of(), List.of(item), null, null), meeting(), project(),
                DAY, (taskId, field) -> taskId, java.util.Set.of(item.id()), java.util.Set.of());
        assertThat(again.actionItems().get(0).id()).isEqualTo(item.id());
        assertThat(normalize(content(List.of(), List.of(item), null, null)).actionItems().get(0).id())
                .isNotEqualTo(item.id());
    }

    @Test
    void aRevisionKeepsWhoItAlreadyNamedAndDropsATaskThatIsGone() {
        // u-9 has left the project since the minutes named them; the linked task no longer exists.
        MinutesContent revised = MinutesRules.normalize(content(List.of("u-9"), List.of(
                new ActionItem(null, "Retest", "", "u-9", "low", null, "open", "t-gone")), null, null), meeting(), project(),
                DAY, (taskId, field) -> null, java.util.Set.of(), java.util.Set.of("u-9"));
        assertThat(revised.attendeeIds()).containsExactly("u-9");
        assertThat(revised.actionItems().get(0).ownerId()).isEqualTo("u-9");
        assertThat(revised.actionItems().get(0).taskId()).isNull();
    }

    @Test
    void aTitleIsOneLineAndDatesStayInRange() {
        MinutesContent clean = normalize(new MinutesContent("Sprint\nreview", null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null));
        assertThat(clean.title()).isEqualTo("Sprint review");
        assertThat(clean.actionItems()).isEmpty(); // missing lists are empty, never null
        assertThatThrownBy(() -> normalize(content(List.of(), List.of(new ActionItem(null, "Later", "", null, null,
                LocalDate.of(12026, 1, 1), null, null)), null, null)))
                .isInstanceOfSatisfying(ValidationException.class,
                        ex -> assertThat(ex.errors()).containsKey("actionItems.0.dueDate"));
        List<String> many = java.util.Collections.nCopies(500, "x");
        assertThatThrownBy(() -> normalize(new MinutesContent("T", null, null, null, null, null, null, null, null, null,
                many, null, null, null, null, null, null)))
                .isInstanceOfSatisfying(ValidationException.class, ex -> assertThat(ex.errors()).containsKey("content"));
    }

    @Test
    void problemsAreNamedByField() {
        List<ActionItem> items = new ArrayList<>();
        items.add(new ActionItem(null, "", "Needs a title", "u-9", "urgent", null, "later", "t-p58"));
        assertThatThrownBy(() -> normalize(content(List.of("u-9"), items, "15:00", "14:00")))
                .isInstanceOfSatisfying(ValidationException.class, ex -> assertThat(ex.errors()).containsKeys(
                        "endTime", "attendeeIds", "actionItems.0.title", "actionItems.0.ownerId",
                        "actionItems.0.priority", "actionItems.0.status", "actionItems.0.taskId"));
        assertThatThrownBy(() -> normalize(new MinutesContent("", null, "9.30", null, null, null, null, List.of(), "x"
                .repeat(4001), List.of(), List.of(), List.of(), List.of(), List.of(), DAY.minusDays(1), "25:00", "")))
                .isInstanceOfSatisfying(ValidationException.class, ex -> assertThat(ex.errors()).containsKeys(
                        "title", "startTime", "objectives", "nextMeetingDate", "nextMeetingTime"));
    }
}
