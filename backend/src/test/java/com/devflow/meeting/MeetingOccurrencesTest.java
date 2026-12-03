package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;

import com.devflow.meeting.MeetingOccurrences.Repeat;
import java.io.File;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class MeetingOccurrencesTest {

    /** The same table the frontend mirror is tested against (src/utils/meetingOccurrences.test.js). */
    @Test
    void matchesTheSharedCases() {
        JsonNode table = JsonMapper.builder().build().readTree(new File("src/test/resources/meeting-occurrences.json"));
        List<String> mismatches = new ArrayList<>();
        int rows = 0;
        for (JsonNode row : table.get("cases")) {
            rows++;
            List<Instant> expected = new ArrayList<>();
            row.get("expected").forEach(value -> expected.add(Instant.parse(value.asString())));
            List<Instant> actual = MeetingOccurrences.between(Instant.parse(row.get("firstStart").asString()),
                    ZoneId.of(row.get("zone").asString()), Repeat.fromValue(row.get("repeat").asString()).orElseThrow(),
                    row.get("duration").asInt(), Instant.parse(row.get("from").asString()),
                    Instant.parse(row.get("to").asString()));
            if (!actual.equals(expected)) {
                mismatches.add(row.get("note").asString() + ": expected " + expected + " but got " + actual);
            }
        }
        assertThat(rows).isGreaterThan(10);
        assertThat(mismatches).isEmpty();
    }

    @Test
    void nextFindsTheComingOccurrence() {
        Instant first = Instant.parse("2026-11-02T01:30:00Z"); // Monday, 9:30 in Manila
        ZoneId manila = ZoneId.of("Asia/Manila");
        // Saturday: the next one is Monday.
        assertThat(MeetingOccurrences.next(first, manila, Repeat.WEEKDAYS, Instant.parse("2026-12-05T03:00:00Z")))
                .contains(Instant.parse("2026-12-07T01:30:00Z"));
        // Exactly at a start: that one.
        assertThat(MeetingOccurrences.next(first, manila, Repeat.WEEKDAYS, Instant.parse("2026-12-07T01:30:00Z")))
                .contains(Instant.parse("2026-12-07T01:30:00Z"));
        // A one-off in the past has none.
        assertThat(MeetingOccurrences.next(first, manila, Repeat.NONE, Instant.parse("2026-11-03T00:00:00Z"))).isEmpty();
        assertThat(MeetingOccurrences.next(first, manila, Repeat.NONE, Instant.parse("2026-11-01T00:00:00Z")))
                .contains(first);
    }

    @Test
    void longRangesStopAtTheLimit() {
        List<Instant> starts = MeetingOccurrences.between(Instant.parse("2020-01-06T09:00:00Z"), ZoneId.of("UTC"),
                Repeat.WEEKDAYS, 15, Instant.parse("2020-01-06T00:00:00Z"), Instant.parse("2030-01-01T00:00:00Z"));
        assertThat(starts).hasSize(MeetingOccurrences.MAX_OCCURRENCES);
    }
}
