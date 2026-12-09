package com.devflow.meeting;

import com.devflow.meeting.MeetingAttachmentResponses.Attachment;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** What the Minutes of Meeting endpoints take and return (MeetingMinutesService). */
public final class MinutesResponses {

    private MinutesResponses() {
    }

    /**
     * A meeting's minutes, by date (newest first): the dates it met (and its next one), each with its
     * minutes (drafts only for people who may write them) and uploaded minutes documents.
     * canWrite: create and edit drafts; canManage: publish, revise, archive and upload documents.
     */
    public record Overview(String meetingId, boolean canWrite, boolean canManage, List<DateEntry> dates) {
    }

    public record DateEntry(LocalDate date, Summary minutes, List<Attachment> files) {
    }

    /** revisionInProgress: a published version is being revised (a draft exists beside it). */
    public record Summary(String id, String status, int revision, boolean revisionInProgress, String updatedBy,
            Instant updatedAt, String publishedBy, Instant publishedAt) {
    }

    /**
     * One date's minutes. published: the latest published revision (null before the first); draft: the
     * working copy (only for people who may edit it). items: the published action items' progress, with
     * what the signed-in user may change. tasks: the linked tasks and bugs they may see (others are left
     * out, and the item shows it tracks something they can't see). decisionNumbers: the Decision Log number
     * of each decision of the published revision, in order (null: not in the log).
     */
    public record Detail(String id, String meetingId, LocalDate date, String status, int revision, long version,
            boolean revisionInProgress, RevisionView published, MinutesContent draft, List<RevisionInfo> revisions,
            List<ItemProgress> items, Map<String, TaskRef> tasks, List<Attachment> files, Permissions permissions,
            String createdBy, Instant createdAt, String updatedBy, Instant updatedAt, String archivedBy,
            Instant archivedAt, List<Integer> decisionNumbers) {
    }

    public record Permissions(boolean canEdit, boolean canPublish, boolean canRevise, boolean canDiscard,
            boolean canDelete, boolean canArchive, boolean canExportDraft) {
    }

    public record RevisionView(int revision, MinutesContent content, String publishedBy, Instant publishedAt) {
    }

    public record RevisionInfo(int revision, String publishedBy, Instant publishedAt) {
    }

    /** A published action item's status now (it may have changed since publishing). */
    public record ItemProgress(String id, String status, String statusUpdatedBy, Instant statusUpdatedAt,
            boolean canUpdate) {
    }

    /** A linked task or bug: its key, title and status now. */
    public record TaskRef(String id, String key, String title, String type, String status) {
    }

    /** Body of create and save: the content. */
    public record ContentRequest(MinutesContent content) {
    }

    /** Body of an action item update. */
    public record ItemRequest(String status) {
    }

    /** What an export is made from (MeetingMinutesService.render makes the file). */
    public record ExportSource(MinutesDocument document, String baseName, String format) {
    }

    /** An exported document. */
    public record Export(String fileName, String contentType, byte[] content) {
    }
}
