package com.devflow.common;

import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Downloads of files people uploaded (QA evidence, bug and meeting attachments), shown in the browser or saved. */
public final class InlineFiles {

    /*
     * The files are uploaded by users, so a download can never run as a page of
     * this site: scripts are off (sandbox) and the browser must not guess another
     * type (nosniff). PDFs skip the sandbox because Chrome won't show them inside one.
     */
    private static final String UPLOAD_CSP = "default-src 'none'; img-src 'self'; media-src 'self'; "
            + "style-src 'unsafe-inline'; sandbox";

    private InlineFiles() {
    }

    /** contentType is the type the server chose from the file's extension, never the uploader's. */
    public static ResponseEntity<byte[]> response(String name, String contentType, byte[] content) {
        return build(name, contentType, content, false);
    }

    /**
     * The same file sent to be saved rather than shown (Content-Disposition: attachment): a Download
     * button, and files the browser should never open itself (Word, Excel, PowerPoint, CSV).
     */
    public static ResponseEntity<byte[]> download(String name, String contentType, byte[] content) {
        return build(name, contentType, content, true);
    }

    private static ResponseEntity<byte[]> build(String name, String contentType, byte[] content, boolean save) {
        MediaType type = MediaType.parseMediaType(contentType);
        if ("text".equals(type.getType()) && type.getCharset() == null) {
            type = new MediaType(type, StandardCharsets.UTF_8);
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(type);
        ContentDisposition.Builder disposition = save ? ContentDisposition.attachment() : ContentDisposition.inline();
        headers.setContentDisposition(disposition.filename(name, StandardCharsets.UTF_8).build());
        headers.set("X-Content-Type-Options", "nosniff");
        if (save || !MediaType.APPLICATION_PDF.equalsTypeAndSubtype(type)) {
            headers.set("Content-Security-Policy", UPLOAD_CSP);
        }
        headers.setCacheControl("private, max-age=3600");
        return new ResponseEntity<>(content, headers, HttpStatus.OK);
    }
}
