package com.devflow.qa;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Map;

/**
 * What can be attached to a test result, from src/utils/testResultValidation.js
 * and src/utils/evidence.js (same limits and messages).
 */
public final class EvidenceRules {

    public static final int MAX_ITEMS = 6;
    public static final int MAX_FILE_MB = 10;
    static final long MAX_FILE_BYTES = MAX_FILE_MB * 1024L * 1024L;
    public static final int NAME_MAX = 255;
    static final int URL_MAX = 2048;
    private static final int LINK_LABEL_MAX = 80;

    /**
     * Screenshots, recordings, PDFs and logs, with the content type each is
     * stored and served as. The browser's own type isn't trusted. SVG isn't
     * accepted because it can contain scripts.
     */
    public static final Map<String, String> CONTENT_TYPES = Map.ofEntries(
            Map.entry("png", "image/png"),
            Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"),
            Map.entry("gif", "image/gif"),
            Map.entry("webp", "image/webp"),
            Map.entry("mp4", "video/mp4"),
            Map.entry("webm", "video/webm"),
            Map.entry("mov", "video/quicktime"),
            Map.entry("pdf", "application/pdf"),
            Map.entry("txt", "text/plain"),
            Map.entry("log", "text/plain"),
            Map.entry("har", "application/json"),
            Map.entry("json", "application/json"));

    /** A link the user pasted: the URL to store, or why it can't be added. */
    record ParsedLink(String url, String error) {
    }

    private EvidenceRules() {
    }

    public static String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot == -1 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** Why a file can't be attached, or null if it can. */
    public static String checkFile(String fileName, long size) {
        if (!CONTENT_TYPES.containsKey(extension(fileName))) {
            return fileName + " can’t be attached. Use an image, video, PDF or text log.";
        }
        if (size > MAX_FILE_BYTES) {
            return fileName + " is " + formatFileSize(size) + ". Files can be up to " + MAX_FILE_MB + " MB.";
        }
        if (fileName.length() > NAME_MAX) {
            return "Rename the file to under " + NAME_MAX + " characters before attaching it.";
        }
        return null;
    }

    /** Only full http(s) links, like the form's link field. */
    static ParsedLink parseLink(String text) {
        if (text.isEmpty()) {
            return new ParsedLink(null, "Paste a link first.");
        }
        URI uri;
        try {
            uri = new URI(text);
        } catch (URISyntaxException ex) {
            return new ParsedLink(null, "Enter a full link, starting with https://");
        }
        if (uri.getScheme() == null) {
            return new ParsedLink(null, "Enter a full link, starting with https://");
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("https") && !scheme.equals("http")) {
            return new ParsedLink(null, "Only http and https links can be added.");
        }
        if (uri.getAuthority() == null) {
            return new ParsedLink(null, "Enter a full link, starting with https://");
        }
        if (text.length() > URL_MAX) {
            return new ParsedLink(null, "Links can be up to " + URL_MAX + " characters.");
        }
        return new ParsedLink(text, null);
    }

    /** "ci.example.com/runs/4821": the label for a link that has no name. */
    static String describeLink(String url) {
        URI uri = URI.create(url);
        String path = uri.getRawPath() == null || uri.getRawPath().equals("/") ? "" : uri.getRawPath();
        String host = uri.getHost() != null ? uri.getHost() : uri.getAuthority();
        String label = host + path;
        return label.length() > LINK_LABEL_MAX ? label.substring(0, LINK_LABEL_MAX) : label;
    }

    /** 812 B, 4.2 KB, 12 MB */
    public static String formatFileSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        String[] units = {"KB", "MB", "GB"};
        double value = bytes / 1024.0;
        int unit = 0;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        String number = value < 10 ? String.format(Locale.ROOT, "%.1f", value) : String.valueOf(Math.round(value));
        return number + " " + units[unit];
    }
}
