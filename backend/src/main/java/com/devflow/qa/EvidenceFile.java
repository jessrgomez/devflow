package com.devflow.qa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

/** The bytes of an evidence file, only loaded when the file is downloaded. */
@Entity
@Table(name = "evidence_files")
public class EvidenceFile {

    @Id
    @Column(name = "evidence_id")
    private String evidenceId;

    @Lob
    private byte[] content;

    protected EvidenceFile() {
    }

    EvidenceFile(String evidenceId, byte[] content) {
        this.evidenceId = evidenceId;
        this.content = content;
    }

    public String getEvidenceId() {
        return evidenceId;
    }

    public byte[] getContent() {
        return content;
    }
}
