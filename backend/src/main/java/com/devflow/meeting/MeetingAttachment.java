package com.devflow.meeting;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A file attached to a meeting (meeting_attachments); its bytes are in {@link MeetingAttachmentFile}. */
@Entity
@Table(name = "meeting_attachments")
public class MeetingAttachment {

    @Id
    private String id;

    @Column(name = "meeting_id")
    private String meetingId;

    private String name;

    @Column(name = "content_type")
    private String contentType;

    private long size;

    @Column(name = "content_sha256")
    private String contentSha256;

    @Column(name = "uploaded_by_id")
    private String uploadedById;

    @Column(name = "created_at")
    private Instant createdAt;

    /** 'file' (the meeting's Attachments) or 'minutes' (an uploaded minutes document). */
    private String category;

    /** The meeting date a minutes document records (null for other files). */
    @Column(name = "occurrence_date")
    private java.time.LocalDate occurrenceDate;

    /** When the people invited were notified about it (null: not yet). */
    @Column(name = "announced_at")
    private Instant announcedAt;

    protected MeetingAttachment() {
    }

    MeetingAttachment(String id, String meetingId, String name, String contentType, long size, String contentSha256,
            String uploadedById, Instant createdAt, Instant announcedAt, String category,
            java.time.LocalDate occurrenceDate) {
        this.id = id;
        this.meetingId = meetingId;
        this.name = name;
        this.contentType = contentType;
        this.size = size;
        this.contentSha256 = contentSha256;
        this.uploadedById = uploadedById;
        this.createdAt = createdAt;
        this.announcedAt = announcedAt;
        this.category = category;
        this.occurrenceDate = occurrenceDate;
    }

    public String getId() {
        return id;
    }

    public String getMeetingId() {
        return meetingId;
    }

    public String getName() {
        return name;
    }

    public String getContentType() {
        return contentType;
    }

    public long getSize() {
        return size;
    }

    public String getContentSha256() {
        return contentSha256;
    }

    public String getUploadedById() {
        return uploadedById;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getAnnouncedAt() {
        return announcedAt;
    }

    public String getCategory() {
        return category;
    }

    public java.time.LocalDate getOccurrenceDate() {
        return occurrenceDate;
    }

    public boolean isMinutes() {
        return MINUTES.equals(category);
    }

    static final String FILE = "file";
    static final String MINUTES = "minutes";
}
