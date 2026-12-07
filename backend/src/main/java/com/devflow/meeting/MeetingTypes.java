package com.devflow.meeting;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The kinds of meeting (meetings.meeting_type), from src/constants/meetingTypes.js. A Daily Standup,
 * Bug Review or Sprint Review is still a meeting (scheduling, invitations, agenda, links, reminders):
 * its type only adds its own section (StandupService, BugReviewService, SprintReviewService).
 */
public final class MeetingTypes {

    public static final String GENERAL = "general";
    public static final String STANDUP = "standup";
    public static final String BUG_REVIEW = "bug_review";
    public static final String SPRINT_REVIEW = "sprint_review";

    /** In the order the form offers them. */
    public static final Map<String, String> LABELS;

    static {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put(GENERAL, "Meeting");
        labels.put(STANDUP, "Daily Standup");
        labels.put(BUG_REVIEW, "Bug Review");
        labels.put(SPRINT_REVIEW, "Sprint Review");
        LABELS = Collections.unmodifiableMap(labels);
    }

    public static final List<String> VALUES = List.copyOf(LABELS.keySet());

    public static boolean isValid(String type) {
        return type != null && LABELS.containsKey(type);
    }

    private MeetingTypes() {
    }
}
