package com.devflow.bug;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

/** The bytes of a {@link BugAttachment}, only loaded for a download. */
@Entity
@Table(name = "bug_attachment_files")
public class BugAttachmentFile {

    @Id
    @Column(name = "attachment_id")
    private String attachmentId;

    @Lob
    private byte[] content;

    protected BugAttachmentFile() {
    }

    BugAttachmentFile(String attachmentId, byte[] content) {
        this.attachmentId = attachmentId;
        this.content = content;
    }

    public byte[] getContent() {
        return content;
    }
}
