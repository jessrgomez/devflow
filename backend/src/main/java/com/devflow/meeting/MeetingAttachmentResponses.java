package com.devflow.meeting;

import java.time.Instant;
import java.util.List;

/** What the meeting attachment endpoints return (MeetingAttachmentService). */
public final class MeetingAttachmentResponses {

    private MeetingAttachmentResponses() {
    }

    /**
     * A meeting's files, newest first. canUpload: the signed-in user may attach files now (it isn't
     * cancelled, and they take part in it or schedule meetings); the limits are the ones the API applies.
     */
    public record MeetingAttachments(String meetingId, boolean canUpload, int maxPerMeeting, int maxPerUpload,
            int maxFileMb, List<Attachment> attachments) {
    }

    /**
     * One file. url shows it (inline, for images and PDFs); downloadUrl saves it. preview: "image"
     * (DevFlow's viewer), "pdf" (the browser's own viewer) or null (download only). canDelete: the
     * signed-in user may remove it now. category: "file", or "minutes" for an uploaded minutes document
     * (with the meeting date it records, occurrenceDate).
     */
    public record Attachment(String id, String meetingId, String name, String extension, String contentType,
            long size, String uploadedById, Instant createdAt, String url, String downloadUrl, String preview,
            boolean canDelete, String category, java.time.LocalDate occurrenceDate) {
    }

    /** A file's bytes with what the download needs to send them; saveOnly: never shown in the browser. */
    public record Download(String name, String contentType, byte[] content, boolean saveOnly) {
    }
}
