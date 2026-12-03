package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class MeetingLinksTest {

    private static final Map<String, String> MESSAGES = Map.of(
            "too_long", MeetingLinks.TOO_LONG,
            "not_a_link", MeetingLinks.NOT_A_LINK,
            "unknown_service", MeetingLinks.UNKNOWN_SERVICE);

    /** The same table the frontend mirror is tested against (src/utils/meetingLink.test.js). */
    @Test
    void matchesTheSharedCases() {
        JsonNode table = JsonMapper.builder().build().readTree(new File("src/test/resources/meeting-links.json"));
        List<String> mismatches = new ArrayList<>();
        int rows = 0;
        for (JsonNode row : table.get("cases")) {
            rows++;
            String url = row.get("url").asString();
            String expected = row.get("error").isNull() ? null : MESSAGES.get(row.get("error").asString());
            String actual = MeetingLinks.check(url);
            if (!java.util.Objects.equals(actual, expected)) {
                mismatches.add(url + ": expected " + expected + " but got " + actual);
            }
        }
        assertThat(rows).isGreaterThan(20);
        assertThat(mismatches).isEmpty();
    }

    @Test
    void longLinksAreRefused() {
        String base = "https://meet.google.com/";
        assertThat(MeetingLinks.check(base + "a".repeat(MeetingLinks.URL_MAX - base.length()))).isNull();
        assertThat(MeetingLinks.check(base + "a".repeat(MeetingLinks.URL_MAX - base.length() + 1)))
                .isEqualTo(MeetingLinks.TOO_LONG);
    }

    @Test
    void nullIsNeverAllowed() {
        assertThat(MeetingLinks.isAllowed(null)).isFalse();
        assertThat(MeetingLinks.isAllowed("https://meet.jit.si/x")).isTrue();
    }
}
