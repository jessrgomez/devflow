package com.devflow.meeting;

import com.devflow.qa.EvidenceRules;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What can be attached to a meeting (src/utils/meetingAttachments.js has the same lists, limits and
 * messages). The files QA evidence and bug attachments take (EvidenceRules: images, videos, PDFs, text
 * logs), and for meetings also Word, Excel and PowerPoint files and CSV, which are only ever
 * downloaded, never shown in the browser. Macro-enabled Office files (.docm, .xlsm, .pptm) and SVG
 * aren't accepted.
 *
 * Nothing the client says about a file is trusted: the type is chosen from the extension, and the
 * bytes must match it (a PNG starts with the PNG signature, an Office file is a real Office file of that
 * kind without macros...), so a renamed file is refused; text files mustn't contain NUL bytes.
 */
final class MeetingAttachmentRules {

    static final int MAX_PER_UPLOAD = EvidenceRules.MAX_ITEMS;
    static final int MAX_PER_MEETING = 20;
    static final int MAX_FILE_MB = EvidenceRules.MAX_FILE_MB;
    static final long MAX_FILE_BYTES = MAX_FILE_MB * 1024L * 1024L;
    static final int NAME_MAX = EvidenceRules.NAME_MAX;

    /** Meeting-only types: documents, spreadsheets and slides. */
    private static final Map<String, String> DOCUMENT_TYPES = Map.of(
            "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "csv", "text/csv");

    /** Every accepted extension, with the content type it is stored and served as. */
    static final Map<String, String> CONTENT_TYPES;

    static {
        Map<String, String> all = new HashMap<>(EvidenceRules.CONTENT_TYPES);
        all.putAll(DOCUMENT_TYPES);
        CONTENT_TYPES = Map.copyOf(all);
    }

    /** Sent as a download (Content-Disposition: attachment), never opened in the browser. */
    static final Set<String> DOWNLOAD_ONLY = DOCUMENT_TYPES.keySet();

    /** What an uploaded minutes document may be: a PDF, a Word document or a text file. */
    static final Set<String> MINUTES_TYPES = Set.of("pdf", "docx", "txt");

    /** Why this file can't be a minutes document (null if it can), before the general checks. */
    static String checkMinutes(String name) {
        String ext = extension(name);
        if (ext.equals("doc")) {
            return name + " is an old Word file (.doc), which can’t be checked for macros. Save it as .docx or PDF.";
        }
        if (!MINUTES_TYPES.contains(ext)) {
            return name + " can’t be uploaded as minutes. Use a PDF, a Word document (.docx) or a text file.";
        }
        return null;
    }

    /** Shown in DevFlow: images in its viewer, PDFs in the browser's own. */
    static final Set<String> IMAGE_PREVIEW = Set.of("png", "jpg", "jpeg", "gif", "webp");
    static final String PDF = "pdf";

    private static final Set<String> TEXT = Set.of("txt", "log", "har", "json", "csv");
    private static final int TEXT_CHECKED_BYTES = 8192;
    private static final int PDF_HEADER_WITHIN = 1024;

    private MeetingAttachmentRules() {
    }

    static String extension(String fileName) {
        return EvidenceRules.extension(fileName);
    }

    /**
     * The name to keep: without any folder some browsers include, without control characters (no line
     * breaks in headers or logs) and invisible format characters (a right-to-left override could make
     * "invoice[U+202E]fdp.docx" look like a PDF), trimmed.
     */
    static String cleanName(String original) {
        String name = original == null ? "" : original;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        StringBuilder clean = new StringBuilder(name.length());
        name.codePoints().filter(c -> !Character.isISOControl(c) && c != 0x2028 && c != 0x2029
                        && Character.getType(c) != Character.FORMAT)
                .forEach(clean::appendCodePoint);
        return clean.toString().trim();
    }

    /** Why this file can't be attached, from its name and size (before reading it), or null if it can. */
    static String check(String name, long size) {
        String ext = extension(name);
        if (name.isEmpty() || name.toLowerCase(Locale.ROOT).equals("." + ext)) {
            return "Give the file a name before attaching it.";
        }
        if (!CONTENT_TYPES.containsKey(ext)) {
            return name + " can’t be attached. Use an image, video, PDF, text file, or a Word, Excel or PowerPoint file.";
        }
        if (name.length() > NAME_MAX) {
            return "Rename the file to under " + NAME_MAX + " characters before attaching it.";
        }
        if (size <= 0) {
            return name + " is empty.";
        }
        if (size > MAX_FILE_BYTES) {
            String shown = EvidenceRules.formatFileSize(size);
            // Just over the limit rounds to "10 MB": say "over" rather than contradict the limit.
            return name + " is " + (shown.equals(MAX_FILE_MB + " MB") ? "over " + shown : shown) + ". Files can be up to "
                    + MAX_FILE_MB + " MB.";
        }
        return null;
    }

    /** Why the file's bytes can't be attached under this name (null if they can): empty, or not that type. */
    static String checkContent(String name, byte[] content) {
        if (content.length == 0) {
            return name + " is empty.";
        }
        String ext = extension(name);
        return contentMatches(ext, content) ? null : name + " isn’t a real ." + ext + " file. Attach the original file.";
    }

    /**
     * The file's bytes are what its extension says it is: the type's signature (a PDF's "%PDF-" may come
     * anywhere in its first 1 KB), a real Office file of that kind without macros (OfficeFileCheck), or
     * text (no NUL bytes, unless it starts with a UTF-16 byte order mark).
     */
    static boolean contentMatches(String ext, byte[] content) {
        return switch (ext) {
            case "png" -> startsWith(content, 0, new byte[] {(byte) 0x89, 'P', 'N', 'G'});
            case "jpg", "jpeg" -> startsWith(content, 0, new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
            case "gif" -> startsWith(content, 0, ascii("GIF87a")) || startsWith(content, 0, ascii("GIF89a"));
            case "webp" -> startsWith(content, 0, ascii("RIFF")) && startsWith(content, 8, ascii("WEBP"));
            case "pdf" -> indexOf(content, ascii("%PDF-"), PDF_HEADER_WITHIN) >= 0;
            case "mp4", "mov" -> startsWith(content, 4, ascii("ftyp")) || startsWith(content, 4, ascii("moov"))
                    || startsWith(content, 4, ascii("wide")) || startsWith(content, 4, ascii("mdat"));
            case "webm" -> startsWith(content, 0, new byte[] {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3});
            case "docx", "xlsx", "pptx" -> startsWith(content, 0, new byte[] {'P', 'K', 0x03, 0x04})
                    && OfficeFileCheck.isClean(ext, content);
            default -> TEXT.contains(ext) && isText(content);
        };
    }

    /** No NUL bytes in the first 8 KB (a text file, not a binary one renamed), or UTF-16 with its BOM. */
    private static boolean isText(byte[] content) {
        if (startsWith(content, 0, new byte[] {(byte) 0xFF, (byte) 0xFE})
                || startsWith(content, 0, new byte[] {(byte) 0xFE, (byte) 0xFF})) {
            return true;
        }
        int end = Math.min(content.length, TEXT_CHECKED_BYTES);
        for (int i = 0; i < end; i++) {
            if (content[i] == 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean startsWith(byte[] content, int offset, byte[] prefix) {
        if (content.length < offset + prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (content[offset + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    /** Where `needle` starts within the first `within` bytes, or -1. */
    private static int indexOf(byte[] content, byte[] needle, int within) {
        int last = Math.min(content.length, within) - needle.length;
        for (int i = 0; i <= last; i++) {
            if (startsWith(content, i, needle)) {
                return i;
            }
        }
        return -1;
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    /** How DevFlow shows the file: image, pdf, or null (a download). */
    static String preview(String name) {
        String ext = extension(name);
        if (IMAGE_PREVIEW.contains(ext)) {
            return "image";
        }
        return PDF.equals(ext) ? "pdf" : null;
    }
}
