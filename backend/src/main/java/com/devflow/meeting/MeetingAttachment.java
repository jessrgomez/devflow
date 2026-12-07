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

    /** When the people invited were notified about it (null: not yet). */
    @Column(name = "announced_at")
    private Instant announcedAt;

    protected MeetingAttachment() {
    }

    MeetingAttachment(String id, String meetingId, String name, String contentType, long size, String contentSha256,
            String uploadedById, Instant createdAt, Instant announcedAt) {
        this.id = id;
        this.meetingId = meetingId;
        this.name = name;
        this.contentType = contentType;
        this.size = size;
        this.contentSha256 = contentSha256;
        this.uploadedById = uploadedById;
        this.createdAt = createdAt;
        this.announcedAt = announcedAt;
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
}
