package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;

import com.devflow.common.TimeSource;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A standup's days (StandupService.recentDays) on a fixed clock: they are days in the meeting's own time
 * zone, never weekend days for a weekday standup, the latest 14 up to today, and stop at a cancellation.
 */
class StandupDaysTest {

    /** 9:30 in Manila (01:30 UTC), Monday to Friday, from Monday 2 November 2026. */
    private static Meeting standup(String repeat, Instant firstStart) {
        Meeting meeting = new Meeting("mtg-test", "p-web", "u-4", Instant.parse("2026-10-30T08:00:00Z"));
        meeting.apply(new MeetingValidator.Values("Daily standup", "", firstStart, "Asia/Manila", 15, repeat, true,
                List.of(), null, List.of(), MeetingTypes.STANDUP, null), Instant.parse("2026-10-30T08:00:00Z"));
        return meeting;
    }

    private static List<LocalDate> daysAt(Meeting meeting, String now) {
        StandupService service = new StandupService(null, null, null, null,
                new TimeSource(Clock.fixed(Instant.parse(now), ZoneOffset.UTC)), null);
        return service.recentDays(meeting);
    }

    @Test
    void aWeekdayStandupsDaysAreItsOwnZonesWeekdays() {
        Meeting meeting = standup("weekdays", Instant.parse("2026-11-02T01:30:00Z"));
        // Sunday 17:00 UTC is already Monday 1:00 in Manila: Monday counts (before its 9:30 start too).
        List<LocalDate> days = daysAt(meeting, "2026-12-06T17:00:00Z");
        assertThat(days).hasSize(14);
        assertThat(days.get(0)).isEqualTo(LocalDate.parse("2026-12-07"));
        assertThat(days.get(1)).isEqualTo(LocalDate.parse("2026-12-04"));
        assertThat(days.get(13)).isEqualTo(LocalDate.parse("2026-11-18"));
        assertThat(days).noneMatch(day -> day.getDayOfWeek() == DayOfWeek.SATURDAY
                || day.getDayOfWeek() == DayOfWeek.SUNDAY);
        assertThat(days).isSortedAccordingTo(java.util.Comparator.reverseOrder());
        // On a Saturday in Manila, the latest is Friday.
        assertThat(daysAt(meeting, "2026-12-05T06:00:00Z").get(0)).isEqualTo(LocalDate.parse("2026-12-04"));
    }

    @Test
    void aCancelledStandupStopsOnTheDayItWasCancelled() {
        Meeting meeting = standup("weekdays", Instant.parse("2026-11-02T01:30:00Z"));
        meeting.cancel("u-4", Instant.parse("2026-12-02T05:00:00Z")); // Wednesday 13:00 in Manila
        assertThat(daysAt(meeting, "2026-12-07T05:00:00Z").get(0)).isEqualTo(LocalDate.parse("2026-12-02"));
    }

    @Test
    void aStandupThatHasntStartedHasNoDaysAndAWeeklyOneMeetsOnItsDay() {
        assertThat(daysAt(standup("weekdays", Instant.parse("2026-12-14T01:30:00Z")), "2026-12-07T05:00:00Z"))
                .isEmpty();
        // Thursdays at 9:30 in Manila, from Thursday 5 November.
        List<LocalDate> weekly = daysAt(standup("weekly", Instant.parse("2026-11-05T01:30:00Z")), "2026-12-07T05:00:00Z");
        assertThat(weekly).containsExactly(LocalDate.parse("2026-12-03"), LocalDate.parse("2026-11-26"),
                LocalDate.parse("2026-11-19"), LocalDate.parse("2026-11-12"), LocalDate.parse("2026-11-05"));
    }

    @Test
    void aOnceOffStandupHasItsOneDay() {
        assertThat(daysAt(standup("none", Instant.parse("2026-12-03T01:30:00Z")), "2026-12-07T05:00:00Z"))
                .containsExactly(LocalDate.parse("2026-12-03"));
    }
}
