package com.devflow.meeting;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

/** The bytes of a {@link MeetingAttachment}, only loaded for a download. */
@Entity
@Table(name = "meeting_attachment_files")
public class MeetingAttachmentFile {

    @Id
    @Column(name = "attachment_id")
    private String attachmentId;

    @Lob
    private byte[] content;

    protected MeetingAttachmentFile() {
    }

    MeetingAttachmentFile(String attachmentId, byte[] content) {
        this.attachmentId = attachmentId;
        this.content = content;
    }

    public byte[] getContent() {
        return content;
    }
}
