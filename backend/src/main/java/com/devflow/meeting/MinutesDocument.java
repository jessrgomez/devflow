package com.devflow.meeting;

import java.util.List;

/**
 * What an exported Minutes of Meeting shows (MinutesPdf, MinutesDocx), with names in place of ids and
 * dates already written out. Plain text throughout.
 *
 * @param revisionLabel "Revision 2 · published Mon, Dec 7 by Sofia Alvarez", or "Draft"
 * @param draft         the working copy: marked DRAFT on every page
 * @param archived      archived minutes: marked as such
 */
record MinutesDocument(String projectName, String title, String when, String organizer, String meetingType,
        List<String> attendees, String objectives, List<Topic> agenda, List<String> discussion,
        List<String> observations, List<String> decisions, List<Item> actionItems, String nextMeeting,
        String revisionLabel, boolean draft, boolean archived) {

    record Topic(String title, String notes) {
    }

    /** An action item as listed: owner's name, due date (yyyy-mm-dd or ''), task key ('' when none). */
    record Item(String title, String description, String owner, String due, String priority, String status,
            String task) {
    }
}
