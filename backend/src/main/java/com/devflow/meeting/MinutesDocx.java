package com.devflow.meeting;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Minutes of Meeting as a Word document (.docx), written directly as WordprocessingML (an Office file is
 * a ZIP of XML parts): no library needed. The same layout as the PDF: a DevFlow band, the title, the
 * meeting's information, each section, the action items as a table, and the revision. Every piece of
 * text is XML-escaped, and characters XML can't hold are dropped.
 */
final class MinutesDocx {

    private static final String NAVY = "0B1F3A";
    private static final String BLUE = "1D4ED8";
    private static final String MUTED = "64748B";
    private static final String SHADE = "F1F5F9";
    private static final String AMBER = "B45309";

    private static final String CONTENT_TYPES = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">\
            <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>\
            <Default Extension="xml" ContentType="application/xml"/>\
            <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>\
            <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>\
            <Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>\
            </Types>""";

    private static final String RELS = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>\
            <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>\
            </Relationships>""";

    private static final String DOCUMENT_RELS = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>\
            </Relationships>""";

    private static final String STYLES = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">\
            <w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:eastAsia="Calibri" w:cs="Calibri"/>\
            <w:color w:val="111827"/><w:sz w:val="20"/><w:szCs w:val="20"/></w:rPr></w:rPrDefault>\
            <w:pPrDefault><w:pPr><w:spacing w:after="80" w:line="264" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults>\
            <w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style>\
            <w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/>\
            <w:pPr><w:spacing w:before="240" w:after="60"/></w:pPr><w:rPr><w:b/><w:sz w:val="36"/><w:szCs w:val="36"/></w:rPr></w:style>\
            <w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/>\
            <w:pPr><w:keepNext/><w:pBdr><w:bottom w:val="single" w:sz="8" w:space="2" w:color="1D4ED8"/></w:pBdr>\
            <w:spacing w:before="280" w:after="100"/><w:outlineLvl w:val="0"/></w:pPr>\
            <w:rPr><w:b/><w:color w:val="0B1F3A"/><w:sz w:val="24"/><w:szCs w:val="24"/></w:rPr></w:style>\
            </w:styles>""";

    private MinutesDocx() {
    }

    static byte[] write(MinutesDocument doc) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bytes)) {
            entry(zip, "[Content_Types].xml", CONTENT_TYPES);
            entry(zip, "_rels/.rels", RELS);
            entry(zip, "word/_rels/document.xml.rels", DOCUMENT_RELS);
            entry(zip, "word/styles.xml", STYLES);
            entry(zip, "word/document.xml", document(doc));
            entry(zip, "docProps/core.xml", core(doc));
            zip.finish();
            return bytes.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException("Couldn’t create the Word document", ex);
        }
    }

    private static void entry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String core(MinutesDocument doc) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\""
                + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>" + escape("Minutes of Meeting: " + doc.title())
                + "</dc:title><dc:creator>DevFlow</dc:creator></cp:coreProperties>";
    }

    private static String document(MinutesDocument doc) {
        StringBuilder body = new StringBuilder();
        // The DevFlow band.
        body.append(paragraph(run("DevFlow", true, 32, "FFFFFF") + run("    Minutes of Meeting · " + doc.projectName(),
                false, 20, "BFDBFE"), "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"" + NAVY + "\"/>"
                + "<w:spacing w:before=\"0\" w:after=\"0\"/><w:ind w:left=\"120\" w:right=\"120\"/>"));
        body.append("<w:p><w:pPr><w:pStyle w:val=\"Title\"/></w:pPr>").append(run(doc.title(), true, 36, null))
                .append("</w:p>");
        String state = doc.draft() ? "DRAFT · not published" : doc.archived() ? "Archived · " + doc.revisionLabel()
                : doc.revisionLabel();
        body.append(paragraph(run(state, doc.draft(), 18, doc.draft() ? AMBER : MUTED), ""));

        body.append(infoTable(doc));
        if (!doc.objectives().isBlank()) {
            body.append(heading("Objectives")).append(paragraph(run(doc.objectives(), false, 20, null), ""));
        }
        if (!doc.agenda().isEmpty()) {
            body.append(heading("Agenda"));
            int n = 1;
            for (MinutesDocument.Topic topic : doc.agenda()) {
                body.append(paragraph(run(n++ + ". " + topic.title(), true, 20, null), "<w:spacing w:after=\"20\"/>"));
                if (!topic.notes().isBlank()) {
                    body.append(paragraph(run(topic.notes(), false, 19, MUTED), "<w:ind w:left=\"360\"/>"));
                }
            }
        }
        bullets(body, "Discussion points", doc.discussion());
        bullets(body, "Important observations", doc.observations());
        bullets(body, "Decisions made", doc.decisions());
        if (!doc.actionItems().isEmpty()) {
            body.append(heading("Action items")).append(itemsTable(doc.actionItems()));
        }
        if (!doc.nextMeeting().isBlank()) {
            body.append(heading("Next meeting")).append(paragraph(run(doc.nextMeeting(), false, 20, null), ""));
        }
        body.append(paragraph(run((doc.draft() ? "DRAFT · " : "") + doc.revisionLabel() + " · Generated by DevFlow",
                false, 16, MUTED), "<w:spacing w:before=\"360\"/>"));
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>"
                + body
                + "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>"
                + "<w:pgMar w:top=\"1000\" w:right=\"1000\" w:bottom=\"1000\" w:left=\"1000\" w:header=\"500\""
                + " w:footer=\"500\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>";
    }

    private static String infoTable(MinutesDocument doc) {
        String[][] rows = {
            {"Date and time", doc.when()},
            {"Kind of meeting", doc.meetingType()},
            {"Organizer", doc.organizer().isBlank() ? "Not recorded" : doc.organizer()},
            {"Attendees", doc.attendees().isEmpty() ? "Not recorded" : String.join(", ", doc.attendees())},
        };
        StringBuilder table = new StringBuilder(tableStart(new int[] {2200, 7700}, "E2E8F0"));
        for (String[] row : rows) {
            table.append("<w:tr>").append(cell(run(row[0], true, 18, MUTED), 2200, SHADE))
                    .append(cell(run(row[1], false, 20, null), 7700, SHADE)).append("</w:tr>");
        }
        return table.append("</w:tbl>").append(paragraph("", "")).toString();
    }

    private static String itemsTable(List<MinutesDocument.Item> items) {
        int[] widths = {3300, 1500, 1100, 1000, 1100, 900};
        String[] headers = {"Action item", "Owner", "Due", "Priority", "Status", "Task"};
        StringBuilder table = new StringBuilder(tableStart(widths, "CBD5E1"));
        table.append("<w:tr><w:trPr><w:tblHeader/></w:trPr>");
        for (int c = 0; c < headers.length; c++) {
            table.append(cell(run(headers[c], true, 18, "FFFFFF"), widths[c], NAVY));
        }
        table.append("</w:tr>");
        int n = 1;
        for (MinutesDocument.Item item : items) {
            String first = run(n++ + ". " + item.title(), true, 19, null)
                    + (item.description().isBlank() ? "" : text("\n" + item.description(), false, 17, MUTED));
            table.append("<w:tr>").append(cell(first, widths[0], null))
                    .append(cell(run(item.owner().isBlank() ? "Unassigned" : item.owner(), false, 19, null), widths[1], null))
                    .append(cell(run(item.due().isBlank() ? "—" : item.due(), false, 19, null), widths[2], null))
                    .append(cell(run(item.priority(), false, 19, null), widths[3], null))
                    .append(cell(run(item.status(), false, 19, null), widths[4], null))
                    .append(cell(run(item.task().isBlank() ? "—" : item.task(), false, 19, BLUE), widths[5], null))
                    .append("</w:tr>");
        }
        return table.append("</w:tbl>").toString();
    }

    private static void bullets(StringBuilder body, String title, List<String> entries) {
        if (entries.isEmpty()) {
            return;
        }
        body.append(heading(title));
        for (String entry : entries) {
            body.append(paragraph(run("•", false, 20, BLUE) + run("\t" + entry, false, 20, null),
                    "<w:tabs><w:tab w:val=\"left\" w:pos=\"300\"/></w:tabs><w:ind w:left=\"300\" w:hanging=\"300\"/>"));
        }
    }

    private static String tableStart(int[] widths, String border) {
        StringBuilder grid = new StringBuilder();
        int total = 0;
        for (int width : widths) {
            grid.append("<w:gridCol w:w=\"").append(width).append("\"/>");
            total += width;
        }
        String line = "w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"" + border + "\"";
        return "<w:tbl><w:tblPr><w:tblW w:w=\"" + total + "\" w:type=\"dxa\"/>"
                + "<w:tblBorders><w:top " + line + "/><w:left " + line + "/><w:bottom " + line + "/><w:right " + line
                + "/><w:insideH " + line + "/><w:insideV " + line + "/></w:tblBorders><w:tblLayout w:type=\"fixed\"/>"
                + "<w:tblCellMar><w:top w:w=\"60\" w:type=\"dxa\"/><w:left w:w=\"100\" w:type=\"dxa\"/>"
                + "<w:bottom w:w=\"60\" w:type=\"dxa\"/><w:right w:w=\"100\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr>"
                + "<w:tblGrid>" + grid + "</w:tblGrid>";
    }

    private static String cell(String runs, int width, String fill) {
        return "<w:tc><w:tcPr><w:tcW w:w=\"" + width + "\" w:type=\"dxa\"/>"
                + (fill == null ? "" : "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"" + fill + "\"/>")
                + "</w:tcPr><w:p><w:pPr><w:spacing w:after=\"0\"/></w:pPr>" + runs + "</w:p></w:tc>";
    }

    private static String heading(String title) {
        return "<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr>" + run(title, true, 24, NAVY) + "</w:p>";
    }

    private static String paragraph(String runs, String properties) {
        return "<w:p>" + (properties.isEmpty() ? "" : "<w:pPr>" + properties + "</w:pPr>") + runs + "</w:p>";
    }

    /** A run of text; line breaks in it become breaks, tabs stay tabs. */
    private static String run(String value, boolean bold, int halfPoints, String color) {
        return text(value, bold, halfPoints, color);
    }

    private static String text(String value, boolean bold, int halfPoints, String color) {
        String properties = "<w:rPr>" + (bold ? "<w:b/>" : "") + (color == null ? "" : "<w:color w:val=\"" + color + "\"/>")
                + "<w:sz w:val=\"" + halfPoints + "\"/><w:szCs w:val=\"" + halfPoints + "\"/></w:rPr>";
        StringBuilder runs = new StringBuilder();
        String[] lines = (value == null ? "" : value).split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            runs.append("<w:r>").append(properties);
            if (i > 0) {
                runs.append("<w:br/>");
            }
            String[] parts = lines[i].split("\t", -1);
            for (int p = 0; p < parts.length; p++) {
                if (p > 0) {
                    runs.append("<w:tab/>");
                }
                runs.append("<w:t xml:space=\"preserve\">").append(escape(parts[p])).append("</w:t>");
            }
            runs.append("</w:r>");
        }
        return runs.toString();
    }

    /** XML-escaped, without the characters XML 1.0 can't contain. */
    static String escape(String value) {
        StringBuilder out = new StringBuilder(value.length());
        value.codePoints().forEach(c -> {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                default -> {
                    boolean allowed = c == 0x9 || c == 0xA || c == 0xD || (c >= 0x20 && c <= 0xD7FF)
                            || (c >= 0xE000 && c <= 0xFFFD) || c >= 0x10000;
                    if (allowed) {
                        out.appendCodePoint(c);
                    }
                }
            }
        });
        return out.toString();
    }
}
