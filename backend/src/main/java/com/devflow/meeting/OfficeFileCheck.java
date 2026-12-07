package com.devflow.meeting;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Whether a .docx, .xlsx or .pptx is really that kind of Office file, without macros: an Office file is
 * a ZIP, so a renamed .docm, .jar or any other ZIP would pass a signature check alone.
 *
 * Only the ZIP's central directory is read (its list of entries), and only one entry is decompressed:
 * [Content_Types].xml, at most 1 MB. No other entry is inflated, so a ZIP bomb costs nothing. The file
 * must declare the main part of its kind (a Word document, a workbook, a presentation), and mustn't
 * declare or contain macros (vbaProject.bin, macroEnabled types) or ActiveX controls. ZIP64 files (only
 * needed above 4 GB or 65,535 entries) and anything unexpected are refused.
 */
final class OfficeFileCheck {

    private static final Map<String, String> MAIN_PART = Map.of(
            "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml",
            "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml",
            "pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml");

    private static final int END_RECORD = 0x06054b50;
    private static final int CENTRAL_HEADER = 0x02014b50;
    private static final int LOCAL_HEADER = 0x04034b50;
    private static final int MAX_ENTRIES = 5000;
    private static final int CONTENT_TYPES_MAX = 1024 * 1024;

    private OfficeFileCheck() {
    }

    static boolean isClean(String ext, byte[] zip) {
        String mainPart = MAIN_PART.get(ext);
        if (mainPart == null) {
            return false;
        }
        try {
            return check(zip, mainPart);
        } catch (RuntimeException | DataFormatException ex) {
            return false; // truncated or malformed
        }
    }

    private static boolean check(byte[] zip, String mainPart) throws DataFormatException {
        int end = findEndRecord(zip);
        if (end < 0) {
            return false;
        }
        int entries = u16(zip, end + 10);
        long directoryOffset = u32(zip, end + 16);
        if (entries == 0xFFFF || directoryOffset == 0xFFFFFFFFL || entries > MAX_ENTRIES) {
            return false;
        }
        int at = Math.toIntExact(directoryOffset);
        byte[] contentTypes = null;
        for (int i = 0; i < entries; i++) {
            if (s32(zip, at) != CENTRAL_HEADER) {
                return false;
            }
            int method = u16(zip, at + 10);
            long compressed = u32(zip, at + 20);
            long size = u32(zip, at + 24);
            int nameLength = u16(zip, at + 28);
            int extraLength = u16(zip, at + 30);
            int commentLength = u16(zip, at + 32);
            long localOffset = u32(zip, at + 42);
            String name = new String(zip, at + 46, nameLength, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
            if (name.endsWith("vbaproject.bin") || name.contains("activex/") || name.endsWith("vbadata.xml")) {
                return false;
            }
            if (name.equals("[content_types].xml")) {
                if (contentTypes != null || size > CONTENT_TYPES_MAX) {
                    return false;
                }
                contentTypes = entryBytes(zip, Math.toIntExact(localOffset), method, compressed);
                if (contentTypes == null) {
                    return false;
                }
            }
            at += 46 + nameLength + extraLength + commentLength;
        }
        if (contentTypes == null) {
            return false;
        }
        String types = new String(contentTypes, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        return types.contains(mainPart) && !types.contains("macroenabled") && !types.contains("vbaproject");
    }

    /** The End of Central Directory record: in the last 22 bytes, or before a comment of up to 64 KB. */
    private static int findEndRecord(byte[] zip) {
        int last = zip.length - 22;
        int first = Math.max(0, last - 0xFFFF);
        for (int i = last; i >= first; i--) {
            if (s32(zip, i) == END_RECORD) {
                return i;
            }
        }
        return -1;
    }

    /** One entry's bytes (stored or deflated), at most CONTENT_TYPES_MAX; null otherwise. */
    private static byte[] entryBytes(byte[] zip, int localOffset, int method, long compressed)
            throws DataFormatException {
        if (s32(zip, localOffset) != LOCAL_HEADER) {
            return null;
        }
        int dataStart = localOffset + 30 + u16(zip, localOffset + 26) + u16(zip, localOffset + 28);
        if (compressed > zip.length - (long) dataStart) {
            return null;
        }
        if (method == 0) {
            return compressed > CONTENT_TYPES_MAX ? null
                    : java.util.Arrays.copyOfRange(zip, dataStart, dataStart + (int) compressed);
        }
        if (method != 8) {
            return null;
        }
        Inflater inflater = new Inflater(true);
        try {
            inflater.setInput(zip, dataStart, (int) compressed);
            byte[] out = new byte[CONTENT_TYPES_MAX + 1];
            int total = 0;
            while (!inflater.finished() && total < out.length) {
                int n = inflater.inflate(out, total, out.length - total);
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    break;
                }
                total += n;
            }
            return total > CONTENT_TYPES_MAX || !inflater.finished() ? null : java.util.Arrays.copyOf(out, total);
        } finally {
            inflater.end();
        }
    }

    private static int u16(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8;
    }

    private static long u32(byte[] b, int i) {
        return s32(b, i) & 0xFFFFFFFFL;
    }

    private static int s32(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 | (b[i + 2] & 0xFF) << 16 | (b[i + 3] & 0xFF) << 24;
    }
}
