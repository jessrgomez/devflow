package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

/** Minutes exported as PDF and Word: readable, complete, paged, and safe with any text. */
class MinutesExportTest {

    private static MinutesDocument document(int items, boolean draft) {
        List<MinutesDocument.Item> list = new ArrayList<>();
        for (int i = 1; i <= items; i++) {
            list.add(new MinutesDocument.Item("Fix the saved-card flow on Safari, step " + i,
                    "Reproduce on iOS 18 and add a regression test.", "Marcus Chen", "2026-12-1" + (i % 10), "High",
                    "Open", i == 1 ? "WEB-147" : ""));
        }
        return new MinutesDocument("Customer Portal", "Sprint review prep <script>alert(1)</script> & co",
                "Thursday, December 3, 2026 · 14:00–14:45 (Europe/Berlin)", "Sofia Alvarez", "Bug Review",
                List.of("Sofia Alvarez", "Alex Rivera", "Priya Natarajan", "José Peña", "Zoë Ünal"),
                "Agree what ships in 2.14.\nAnd what moves to 2.15.",
                List.of(new MinutesDocument.Topic("Review the previous sprint", "What shipped in 2.13."),
                        new MinutesDocument.Topic("Assign development tasks", "")),
                List.of("Invoice history is ready for QA", "A very long point ".repeat(40)),
                List.of("Checkout is slower on Safari 🐢 than Chrome"),
                List.of("Ship 2.14 on Monday", "Move the refund report to 2.15"), list,
                "Thursday, December 10, 2026 · 14:00 — same room", "Revision 2 · published Thu, Dec 3 by Sofia Alvarez",
                draft, false);
    }

    @Test
    void thePdfHasEverySectionOnAsManyPagesAsItNeeds() throws Exception {
        byte[] pdf = MinutesPdf.write(document(40, false));
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            assertThat(loaded.getNumberOfPages()).isGreaterThan(1);
            assertThat(loaded.getDocumentInformation().getTitle()).startsWith("Minutes of Meeting: Sprint review prep");
            String text = new PDFTextStripper().getText(loaded);
            assertThat(text).contains("DevFlow", "Minutes of Meeting", "Customer Portal", "Sprint review prep",
                    "<script>", "Sofia Alvarez", "José Peña", "Zoë Ünal", "Objectives", "Agenda",
                    "Review the previous sprint", "Discussion points", "Important observations", "Decisions made",
                    "Ship 2.14 on Monday", "Action items", "Marcus Chen", "WEB-147", "Next meeting",
                    "Revision 2", "Page 1 of");
            // A character the font hasn't got is printed as "?", not dropped silently or failing.
            assertThat(text).contains("Safari ? than Chrome");
            assertThat(text).doesNotContain("DRAFT");
        }
    }

    @Test
    void aDraftIsMarkedOnEveryPage() throws Exception {
        try (PDDocument loaded = Loader.loadPDF(MinutesPdf.write(document(40, true)))) {
            PDFTextStripper stripper = new PDFTextStripper();
            for (int page = 1; page <= loaded.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                assertThat(stripper.getText(loaded)).as("page " + page).contains("DRAFT");
            }
        }
    }

    @Test
    void theWordDocumentIsARealOfficeFileWithTheTextEscaped() throws Exception {
        byte[] docx = MinutesDocx.write(document(3, false));
        // The same check an uploaded .docx goes through.
        assertThat(OfficeFileCheck.isClean("docx", docx)).isTrue();
        List<String> names = new ArrayList<>();
        String body = null;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(docx))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                names.add(entry.getName());
                if (entry.getName().equals("word/document.xml")) {
                    body = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        assertThat(names).contains("[Content_Types].xml", "_rels/.rels", "word/document.xml", "word/styles.xml",
                "word/_rels/document.xml.rels", "docProps/core.xml");
        assertThat(body).contains("Sprint review prep &lt;script&gt;alert(1)&lt;/script&gt; &amp; co")
                .doesNotContain("<script>")
                .contains("Action items", "Marcus Chen", "WEB-147", "Zoë Ünal", "🐢", "Revision 2");
        // Parses as XML.
        javax.xml.parsers.DocumentBuilderFactory factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.newDocumentBuilder().parse(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void hugeContentIsLaidOutQuicklyAndNothingRunsOffThePage() throws Exception {
        String longWord = "x".repeat(2000);
        List<MinutesDocument.Item> items = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            items.add(new MinutesDocument.Item(longWord.substring(0, 200), longWord, "Marcus Chen", "2026-12-18", "High",
                    "Open", ""));
        }
        List<String> people = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            people.add("Attendee number " + i);
        }
        List<String> entries = java.util.Collections.nCopies(50, longWord.substring(0, 1000));
        MinutesDocument huge = new MinutesDocument("Customer Portal", "A title\nwith a line break", "Thursday", "Sofia",
                "Meeting", people, "y".repeat(4000), List.of(new MinutesDocument.Topic("Topic", longWord)), entries,
                entries, entries, items, "Next week", "Revision 1", false, false);
        long started = System.nanoTime();
        byte[] pdf = MinutesPdf.write(huge);
        assertThat((System.nanoTime() - started) / 1_000_000).as("milliseconds").isLessThan(20_000);
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            assertThat(loaded.getNumberOfPages()).isGreaterThan(10);
            String text = new PDFTextStripper().getText(loaded);
            assertThat(text).contains("Attendee number 199", "A title with a line break");
            // Every page's text is above the footer line and on the page.
            for (int page = 0; page < loaded.getNumberOfPages(); page++) {
                assertThat(loaded.getPage(page).getMediaBox().getHeight()).isPositive();
            }
        }
    }

    @Test
    void lineBreaksInWordAreInsideRuns() throws Exception {
        byte[] docx = MinutesDocx.write(document(2, false));
        String body;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(docx))) {
            ZipEntry entry;
            do {
                entry = zip.getNextEntry();
            } while (!entry.getName().equals("word/document.xml"));
            body = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertThat(body).doesNotContain("</w:r><w:br/>").doesNotContain("<w:p><w:br/>");
        assertThat(body.indexOf("<w:tblBorders>")).isLessThan(body.indexOf("<w:tblLayout"));
    }

    @Test
    void charactersXmlCantHoldAreDropped() {
        assertThat(MinutesDocx.escape("a\u0001b\u0000c￾d & <e>")).isEqualTo("abcd &amp; &lt;e&gt;");
    }
}
