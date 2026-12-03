package com.devflow.meeting;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * When a meeting happens: the repeat expansion, mirrored by src/utils/meetingOccurrences.js (same
 * results, tested with the same cases). Pure: no database, no clock.
 *
 * A meeting repeats in its own time zone, at the same local time: a 9:30 standup in Europe/Berlin is
 * at 9:30 there in winter and in summer (its UTC time moves by an hour). On a day when that local
 * time doesn't exist (the clocks jump forward over it) it moves forward by the jump, and when it
 * exists twice (the clocks go back) it is the first of the two, as java.time resolves them.
 */
public final class MeetingOccurrences {

    /** How often a meeting repeats (meetings.repeat_rule). */
    public enum Repeat {
        NONE("none"),
        /** Monday to Friday, in the meeting's time zone. */
        WEEKDAYS("weekdays"),
        WEEKLY("weekly");

        private final String value;

        Repeat(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static Optional<Repeat> fromValue(String value) {
            return Arrays.stream(values()).filter(repeat -> repeat.value.equals(value)).findFirst();
        }
    }

    /** No list is longer than this (a range of 62 days of weekdays is 45). */
    static final int MAX_OCCURRENCES = 500;

    private MeetingOccurrences() {
    }

    /**
     * The starts of the occurrences that overlap [from, to): starting before {@code to} and ending
     * after {@code from}, oldest first. A weekday meeting's first start is on a weekday (see
     * MeetingValidator); the first start itself is always the first occurrence.
     *
     * @param durationMinutes 0 for the occurrences starting after {@code from} (reminders)
     */
    public static List<Instant> between(Instant firstStart, ZoneId zone, Repeat repeat, int durationMinutes,
            Instant from, Instant to) {
        List<Instant> starts = new ArrayList<>();
        Duration length = Duration.ofMinutes(durationMinutes);
        if (!to.isAfter(from) || !firstStart.isBefore(to)) {
            return starts;
        }
        if (repeat == Repeat.NONE) {
            if (firstStart.plus(length).isAfter(from)) {
                starts.add(firstStart);
            }
            return starts;
        }
        LocalDateTime first = LocalDateTime.ofInstant(firstStart, zone);
        LocalTime time = first.toLocalTime();
        LocalDate firstDate = first.toLocalDate();
        // Start a little before the range (a day and the meeting's length), never before the first date.
        LocalDate fromDate = LocalDateTime.ofInstant(from.minus(length).minus(Duration.ofDays(1)), zone).toLocalDate();
        LocalDate date = fromDate.isAfter(firstDate) ? fromDate : firstDate;
        if (repeat == Repeat.WEEKLY) {
            long weeks = ChronoUnit.WEEKS.between(firstDate, date);
            date = firstDate.plusWeeks(weeks);
        }
        while (starts.size() < MAX_OCCURRENCES) {
            if (repeat == Repeat.WEEKLY || isWeekday(date)) {
                Instant start = ZonedDateTime.of(date, time, zone).toInstant();
                if (!start.isBefore(to)) {
                    break;
                }
                if (start.plus(length).isAfter(from) && !start.isBefore(firstStart)) {
                    starts.add(start);
                }
            }
            date = repeat == Repeat.WEEKLY ? date.plusWeeks(1) : date.plusDays(1);
        }
        return starts;
    }

    /** The first start at or after {@code from}, if the meeting has one (it may not repeat). */
    public static Optional<Instant> next(Instant firstStart, ZoneId zone, Repeat repeat, Instant from) {
        Instant to = repeat == Repeat.NONE ? firstStart.plusMillis(1) : from.plus(Duration.ofDays(8));
        return between(firstStart, zone, repeat, 0, from.minusMillis(1), to).stream().findFirst();
    }

    public static boolean isWeekday(LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY;
    }
}
