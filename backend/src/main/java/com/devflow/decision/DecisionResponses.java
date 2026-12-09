package com.devflow.decision;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** What the Decision Log endpoints take and return (DecisionService). */
public final class DecisionResponses {

    private DecisionResponses() {
    }

    /**
     * A project's decisions that match the filters, newest decision first. total: how many match;
     * items holds at most DecisionService.LIST_MAX of them (truncated when there are more).
     * canManage: may record decisions, edit them and change their status (meetings.manage).
     */
    public record DecisionList(String projectId, List<Decision> items, int total, boolean truncated,
            boolean canManage) {
    }

    /**
     * One decision. source: manual or minutes; for minutes, the meeting, the date it met, the minutes and
     * the revision the decision first appeared in (its text and date are the minutes' own: canEditText is
     * false). supersededBy: the decision that replaced it; supersedes: the ones it replaced. tasks: the
     * linked work the signed-in user can see; hiddenTaskCount: linked bugs they can't (no Issues & Bugs).
     */
    public record Decision(String id, String projectId, int number, String title, String rationale, LocalDate decidedOn,
            List<String> deciderIds, String source, String meetingId, String meetingTitle, LocalDate occurrenceDate,
            String minutesId, Integer minutesRevision, String status, String statusReason, Ref supersededBy,
            List<Ref> supersedes, List<TaskRef> tasks, int hiddenTaskCount, String recordedBy, Instant recordedAt,
            String updatedBy, Instant updatedAt, String statusChangedBy, Instant statusChangedAt, long version,
            boolean canEdit, boolean canEditText) {
    }

    /** Another decision of the project, by number. */
    public record Ref(String id, int number, String title) {
    }

    /** A linked task, story or bug: its key, title, type and status now. */
    public record TaskRef(String id, String key, String title, String type, String status) {
    }

    /**
     * Body of recording (POST) and editing (PUT) a decision. On a decision from the minutes, title,
     * decidedOn and meetingId are the minutes' own: leave them out, or send them unchanged. supersedesId
     * (recording only): an active decision of the project this one replaces (it becomes superseded).
     */
    public record DecisionRequest(String title, String rationale, LocalDate decidedOn, List<String> deciderIds,
            List<String> taskIds, String meetingId, String supersedesId) {
    }

    /**
     * Body of a status change: active, superseded (supersededById: the decision that replaced it) or
     * reversed (reason: why, required). Withdrawn is set by the minutes only.
     */
    public record StatusRequest(String status, String reason, String supersededById) {
    }
}
