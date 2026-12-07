package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

/** What can be attached to a meeting: types, names, sizes, and bytes that match the extension. */
class MeetingAttachmentRulesTest {

    private static byte[] bytes(int... values) {
        byte[] result = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            result[i] = (byte) values[i];
        }
        return result;
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static final Map<String, String> MAIN = Map.of(
            "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml",
            "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml",
            "pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml",
            "docm", "application/vnd.ms-word.document.macroEnabled.main+xml");

    /** A minimal Office file of this kind ("docm": a macro-enabled Word file), with any extra entries. */
    static byte[] officeFile(String kind, String... extraEntries) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zip.write(("<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Override PartName=\"/main.xml\" ContentType=\"" + MAIN.get(kind) + "\"/></Types>")
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("main.xml"));
            zip.write("<document/>".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            for (String entry : extraEntries) {
                zip.putNextEntry(new ZipEntry(entry));
                zip.write(new byte[] {1, 2, 3});
                zip.closeEntry();
            }
            zip.finish();
            return bytes.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /** Any ZIP that isn't an Office file. */
    static byte[] plainZip() {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("payload.class"));
            zip.write(new byte[] {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});
            zip.closeEntry();
            zip.finish();
            return bytes.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @Test
    void eachTypesBytesAreRecognised() {
        assertThat(MeetingAttachmentRules.contentMatches("png", bytes(0x89, 'P', 'N', 'G', 13, 10))).isTrue();
        assertThat(MeetingAttachmentRules.contentMatches("jpg", bytes(0xFF, 0xD8, 0xFF, 0xE0))).isTrue();
        assertThat(MeetingAttachmentRules.contentMatches("jpeg", bytes(0xFF, 0xD8, 0xFF, 0xDB))).isTrue();
        assertThat(MeetingAttachmentRules.contentMatches("gif", ascii("GIF89a..."))).isTrue();
        assertThat(MeetingAttachmentRules.contentMatches("webp", ascii("RIFF\u0000\u0000\u0000\u0000WEBPVP8 "))).isTrue();
        assertThat(MeetingAttachmentRules.contentMatches("pdf", ascii("%PDF-1.4"))).isTrue();
        assertThat(MeetingAttachmentRules.contentMatches("mp4", ascii("\u0000\u0000\u0000\u0018ftypmp42"))).isTrue();
        assertThat(MeetingAttachmentRules.contentMatches("mov", ascii("\u0000\u0000\u0000\u0014ftypqt  "))).isTrue();
        assertThat(MeetingAttachmentRules.contentMatches("webm", bytes(0x1A, 0x45, 0xDF, 0xA3, 1))).isTrue();
        for (String office : new String[] {"docx", "xlsx", "pptx"}) {
            assertThat(MeetingAttachmentRules.contentMatches(office, officeFile(office))).as(office).isTrue();
        }
        // A PDF's header may come after a little junk (the spec allows the first 1 KB).
        assertThat(MeetingAttachmentRules.contentMatches("pdf", ascii("\r\n\u00ef\u00bb\u00bf%PDF-1.7"))).isTrue();
        // UTF-16 text (PowerShell's ">", Excel's "Unicode text") has NUL bytes but starts with a BOM.
        assertThat(MeetingAttachmentRules.contentMatches("csv", bytes(0xFF, 0xFE, 'a', 0, ',', 0, 'b', 0))).isTrue();
        assertThat(MeetingAttachmentRules.contentMatches("txt", bytes(0xFE, 0xFF, 0, 'a'))).isTrue();
        for (String text : new String[] {"txt", "log", "csv", "json", "har"}) {
            assertThat(MeetingAttachmentRules.contentMatches(text, ascii("name,count\nAlex,3\n"))).isTrue();
        }
    }

    @Test
    void renamedOrTruncatedFilesAreNot() {
        assertThat(MeetingAttachmentRules.contentMatches("png", ascii("<html>"))).isFalse();
        assertThat(MeetingAttachmentRules.contentMatches("png", bytes(0x89, 'P'))).isFalse(); // too short
        assertThat(MeetingAttachmentRules.contentMatches("jpg", ascii("%PDF-1.4"))).isFalse();
        assertThat(MeetingAttachmentRules.contentMatches("webp", ascii("RIFF\u0000\u0000\u0000\u0000WAVE"))).isFalse();
        assertThat(MeetingAttachmentRules.contentMatches("pdf", bytes('M', 'Z', 0x90, 0))).isFalse();
        assertThat(MeetingAttachmentRules.contentMatches("docx", ascii("{\\rtf1"))).isFalse();
        assertThat(MeetingAttachmentRules.contentMatches("docx", bytes('P', 'K', 3, 4, 20))).isFalse(); // a bare signature
        assertThat(MeetingAttachmentRules.contentMatches("docx", plainZip())).isFalse(); // a renamed .jar or .zip
        assertThat(MeetingAttachmentRules.contentMatches("xlsx", officeFile("docx"))).isFalse(); // the wrong kind
        assertThat(MeetingAttachmentRules.contentMatches("docx", officeFile("docm"))).isFalse(); // a renamed .docm
        assertThat(MeetingAttachmentRules.contentMatches("docx", officeFile("docx", "word/vbaProject.bin"))).isFalse();
        assertThat(MeetingAttachmentRules.contentMatches("xlsx", officeFile("xlsx", "xl/activeX/activeX1.xml"))).isFalse();
        byte[] truncated = officeFile("pptx");
        assertThat(MeetingAttachmentRules.contentMatches("pptx", java.util.Arrays.copyOf(truncated, truncated.length - 30)))
                .isFalse();
        assertThat(MeetingAttachmentRules.contentMatches("pdf", ascii(" ".repeat(1100) + "%PDF-1.7"))).isFalse();
        assertThat(MeetingAttachmentRules.contentMatches("txt", bytes('o', 'k', 0, 'x'))).isFalse();
        assertThat(MeetingAttachmentRules.contentMatches("exe", bytes('M', 'Z'))).isFalse();
        assertThat(MeetingAttachmentRules.contentMatches("svg", ascii("<svg/>"))).isFalse();
    }

    @Test
    void onlyTheAcceptedTypesAndSizesPass() {
        assertThat(MeetingAttachmentRules.check("report.xlsx", 2048)).isNull();
        assertThat(MeetingAttachmentRules.check("Slides.PPTX", 2048)).isNull(); // the extension's case doesn't matter
        assertThat(MeetingAttachmentRules.check("budget.xlsm", 10)).contains("can’t be attached");
        assertThat(MeetingAttachmentRules.check("letter.docm", 10)).contains("can’t be attached");
        assertThat(MeetingAttachmentRules.check("logo.svg", 10)).contains("can’t be attached");
        assertThat(MeetingAttachmentRules.check("README", 10)).contains("can’t be attached");
        assertThat(MeetingAttachmentRules.check("a.pdf", 0)).isEqualTo("a.pdf is empty.");
        assertThat(MeetingAttachmentRules.check("a.pdf", 10L * 1024 * 1024)).isNull();
        assertThat(MeetingAttachmentRules.check("a.pdf", 12L * 1024 * 1024))
                .isEqualTo("a.pdf is 12 MB. Files can be up to 10 MB.");
        assertThat(MeetingAttachmentRules.check("a.pdf", 10L * 1024 * 1024 + 1))
                .isEqualTo("a.pdf is over 10 MB. Files can be up to 10 MB.");
        assertThat(MeetingAttachmentRules.check(".PNG", 10)).isEqualTo("Give the file a name before attaching it.");
        assertThat(MeetingAttachmentRules.check("", 10)).isEqualTo("Give the file a name before attaching it.");
        assertThat(MeetingAttachmentRules.checkContent("a.png", new byte[0])).isEqualTo("a.png is empty.");
    }

    @Test
    void namesLoseFoldersAndControlCharacters() {
        assertThat(MeetingAttachmentRules.cleanName("C:\\fakepath\\spec.pdf")).isEqualTo("spec.pdf");
        assertThat(MeetingAttachmentRules.cleanName("/home/alex/shots/a.png")).isEqualTo("a.png");
        assertThat(MeetingAttachmentRules.cleanName("  plan\r\n\u0000\u2028 v2.docx ")).isEqualTo("plan v2.docx");
        assertThat(MeetingAttachmentRules.cleanName(null)).isEmpty();
        assertThat(MeetingAttachmentRules.cleanName("Résumé – final.pdf")).isEqualTo("Résumé – final.pdf");
        // A right-to-left override (U+202E) would show "invoice[U+202E]fdp.docx" as "invoicexcod.pdf".
        assertThat(MeetingAttachmentRules.cleanName("invoice\u202Efdp.docx")).isEqualTo("invoicefdp.docx");
        assertThat(MeetingAttachmentRules.cleanName("sp\u200Bec\uFEFF.pdf")).isEqualTo("spec.pdf");
    }

    @Test
    void onlyImagesAndPdfsArePreviewedAndOfficeFilesAreDownloadOnly() {
        assertThat(MeetingAttachmentRules.preview("a.webp")).isEqualTo("image");
        assertThat(MeetingAttachmentRules.preview("a.pdf")).isEqualTo("pdf");
        assertThat(MeetingAttachmentRules.preview("a.mp4")).isNull();
        assertThat(MeetingAttachmentRules.preview("a.docx")).isNull();
        assertThat(MeetingAttachmentRules.DOWNLOAD_ONLY).containsExactlyInAnyOrder("docx", "xlsx", "pptx", "csv");
    }
}
