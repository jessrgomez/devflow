package com.devflow.qa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A file (its bytes are an EvidenceFile with the same id) or a link attached to a test result. */
@Entity
@Table(name = "evidence")
public class Evidence {

    static final String FILE = "file";
    static final String LINK = "link";

    @Id
    private String id;

    @Column(name = "result_id")
    private String resultId;

    /** Order on the result: files first, then links, as they were added. */
    private int position;

    private String type;

    private String name;

    /** Links only. A file's download URL is built from its id. */
    private String url;

    @Column(name = "content_type")
    private String contentType;

    private Long size;

    protected Evidence() {
    }

    private Evidence(String id, String resultId, int position, String type, String name, String url,
            String contentType, Long size) {
        this.id = id;
        this.resultId = resultId;
        this.position = position;
        this.type = type;
        this.name = name;
        this.url = url;
        this.contentType = contentType;
        this.size = size;
    }

    static Evidence file(String id, String resultId, int position, String name, String contentType, long size) {
        return new Evidence(id, resultId, position, FILE, name, null, contentType, size);
    }

    static Evidence link(String id, String resultId, int position, String name, String url) {
        return new Evidence(id, resultId, position, LINK, name, url, null, null);
    }

    public String getId() {
        return id;
    }

    public String getResultId() {
        return resultId;
    }

    public int getPosition() {
        return position;
    }

    public String getType() {
        return type;
    }

    public String getName() {
        return name;
    }

    public String getUrl() {
        return url;
    }

    public String getContentType() {
        return contentType;
    }

    public Long getSize() {
        return size;
    }
}
