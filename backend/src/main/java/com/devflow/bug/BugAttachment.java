package com.devflow.bug;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A file attached to a bug (bug_attachments); its bytes are in {@link BugAttachmentFile}. */
@Entity
@Table(name = "bug_attachments")
public class BugAttachment {

    @Id
    private String id;

    @Column(name = "task_id")
    private String taskId;

    private String name;

    @Column(name = "content_type")
    private String contentType;

    private long size;

    @Column(name = "uploaded_by_id")
    private String uploadedById;

    @Column(name = "created_at")
    private Instant createdAt;

    protected BugAttachment() {
    }

    BugAttachment(String id, String taskId, String name, String contentType, long size, String uploadedById,
            Instant createdAt) {
        this.id = id;
        this.taskId = taskId;
        this.name = name;
        this.contentType = contentType;
        this.size = size;
        this.uploadedById = uploadedById;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getTaskId() {
        return taskId;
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

    public String getUploadedById() {
        return uploadedById;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
