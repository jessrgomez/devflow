package com.devflow.meeting;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.util.Matrix;

/**
 * Minutes of Meeting as a PDF (A4): a DevFlow header, the meeting's information, each section, the
 * action items as a table, and on every page a footer with the revision and page number (DRAFT across
 * a draft's pages). Text is set in Noto Sans (bundled, SIL Open Font License), embedded as a subset;
 * a character the font lacks is printed as "?".
 */
final class MinutesPdf {

    private static final PDRectangle PAGE = PDRectangle.A4;
    private static final float MARGIN = 50;
    private static final float WIDTH = PAGE.getWidth() - 2 * MARGIN;
    private static final float BOTTOM = 60;
    private static final Color NAVY = new Color(11, 31, 58);
    private static final Color BLUE = new Color(29, 78, 216);
    private static final Color TEXT = new Color(17, 24, 39);
    private static final Color MUTED = new Color(100, 116, 139);
    private static final Color LINE = new Color(226, 232, 240);
    private static final Color SHADE = new Color(248, 250, 252);

    private final PDDocument pdf;
    private final PDType0Font regular;
    private final PDType0Font bold;
    private final MinutesDocument doc;
    private static volatile Map<String, byte[]> fontBytes;

    private final Map<PDType0Font, Map<Integer, Float>> widths = new HashMap<>();
    private final Map<Integer, Boolean> printable = new HashMap<>();
    private final List<PDPage> pages = new ArrayList<>();
    private PDPageContentStream out;
    private float y;

    private MinutesPdf(PDDocument pdf, MinutesDocument doc) throws IOException {
        this.pdf = pdf;
        this.doc = doc;
        this.regular = font("fonts/NotoSans-Regular.ttf");
        this.bold = font("fonts/NotoSans-Bold.ttf");
    }

    static byte[] write(MinutesDocument doc) {
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            new MinutesPdf(pdf, doc).render();
            PDDocumentInformation info = pdf.getDocumentInformation();
            info.setTitle("Minutes of Meeting: " + doc.title());
            info.setCreator("DevFlow");
            pdf.save(bytes);
            return bytes.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException("Couldn’t create the PDF", ex);
        }
    }

    private PDType0Font font(String path) throws IOException {
        return PDType0Font.load(pdf, new java.io.ByteArrayInputStream(fontBytes().get(path)), true);
    }

    /** The bundled fonts' bytes, read from the jar once. */
    private static Map<String, byte[]> fontBytes() throws IOException {
        Map<String, byte[]> loaded = fontBytes;
        if (loaded == null) {
            Map<String, byte[]> read = new HashMap<>();
            for (String path : List.of("fonts/NotoSans-Regular.ttf", "fonts/NotoSans-Bold.ttf")) {
                try (InputStream in = MinutesPdf.class.getClassLoader().getResourceAsStream(path)) {
                    if (in == null) {
                        throw new IOException("Missing font " + path);
                    }
                    read.put(path, in.readAllBytes());
                }
            }
            loaded = Map.copyOf(read);
            fontBytes = loaded;
        }
        return loaded;
    }

    private void render() throws IOException {
        newPage(true);
        info();
        if (!doc.objectives().isBlank()) {
            heading("Objectives");
            paragraph(doc.objectives(), regular, 10, TEXT);
        }
        if (!doc.agenda().isEmpty()) {
            heading("Agenda");
            int n = 1;
            for (MinutesDocument.Topic topic : doc.agenda()) {
                paragraph(n++ + ". " + topic.title(), bold, 10, TEXT);
                if (!topic.notes().isBlank()) {
                    indented(topic.notes(), 16);
                }
            }
        }
        bullets("Discussion points", doc.discussion());
        bullets("Important observations", doc.observations());
        bullets("Decisions made", doc.decisions());
        if (!doc.actionItems().isEmpty()) {
            heading("Action items");
            itemsTable();
        }
        if (!doc.nextMeeting().isBlank()) {
            heading("Next meeting");
            paragraph(doc.nextMeeting(), regular, 10, TEXT);
        }
        out.close();
        footers();
    }

    // ---------- Pages ----------

    private void newPage(boolean first) throws IOException {
        if (out != null) {
            out.close();
        }
        PDPage page = new PDPage(PAGE);
        pdf.addPage(page);
        pages.add(page);
        out = new PDPageContentStream(pdf, page);
        if (doc.draft()) {
            watermark();
        }
        float top = PAGE.getHeight();
        if (first) {
            fill(NAVY, 0, top - 92, PAGE.getWidth(), 92);
            text("DevFlow", bold, 22, Color.WHITE, MARGIN, top - 44);
            text("Minutes of Meeting", regular, 11, new Color(191, 219, 254), MARGIN, top - 64);
            String project = clean(doc.projectName(), regular);
            text(project, regular, 10, new Color(191, 219, 254), PAGE.getWidth() - MARGIN - width(project, regular, 10),
                    top - 44);
            y = top - 92 - 32;
            for (String line : wrap(doc.title(), bold, 18, WIDTH)) {
                text(line, bold, 18, TEXT, MARGIN, y);
                y -= 24;
            }
            String state = doc.draft() ? "DRAFT · not published" : doc.archived() ? "Archived · " + doc.revisionLabel()
                    : doc.revisionLabel();
            text(clean(state, regular), regular, 9, doc.draft() ? new Color(180, 83, 9) : MUTED, MARGIN, y + 4);
            y -= 18;
        } else {
            text("DevFlow · Minutes of Meeting", bold, 9, NAVY, MARGIN, top - 34);
            // Shortened so it never runs into the label on the left.
            String title = fit(doc.title(), regular, 9, PAGE.getWidth() - 2 * MARGIN - 170);
            text(title, regular, 9, MUTED, PAGE.getWidth() - MARGIN - width(title, regular, 9), top - 34);
            line(MARGIN, top - 42, PAGE.getWidth() - MARGIN, top - 42);
            y = top - 64;
        }
    }

    /** Room for `height` more points on this page, or a new page. */
    private void need(float height) throws IOException {
        if (y - height < BOTTOM) {
            newPage(false);
        }
    }

    private void watermark() throws IOException {
        out.saveGraphicsState();
        out.setNonStrokingColor(new Color(254, 243, 199));
        out.beginText();
        out.setFont(bold, 110);
        out.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(45), 150, 260));
        out.showText("DRAFT");
        out.endText();
        out.restoreGraphicsState();
    }

    private void footers() throws IOException {
        int total = pages.size();
        for (int i = 0; i < total; i++) {
            try (PDPageContentStream footer = new PDPageContentStream(pdf, pages.get(i),
                    PDPageContentStream.AppendMode.APPEND, true, true)) {
                out = footer;
                line(MARGIN, 42, PAGE.getWidth() - MARGIN, 42);
                String left = clean((doc.draft() ? "DRAFT · " : "") + doc.revisionLabel(), regular);
                String right = "Page " + (i + 1) + " of " + total;
                text(left, regular, 8, MUTED, MARGIN, 30);
                text(right, regular, 8, MUTED, PAGE.getWidth() - MARGIN - width(right, regular, 8), 30);
            }
        }
    }

    // ---------- Blocks ----------

    private void info() throws IOException {
        String[][] rows = {
            {"Date and time", doc.when()},
            {"Kind of meeting", doc.meetingType()},
            {"Organizer", doc.organizer().isBlank() ? "Not recorded" : doc.organizer()},
            {"Attendees", doc.attendees().isEmpty() ? "Not recorded" : String.join(", ", doc.attendees())},
        };
        float labelWidth = 110;
        float valueWidth = WIDTH - labelWidth - 16;
        y -= 6;
        for (String[] row : rows) {
            List<String> lines = wrap(row[1], regular, 10, valueWidth);
            for (int i = 0; i < lines.size(); i++) {
                need(14);
                fill(SHADE, MARGIN, y - 4, WIDTH, 14 + (i == 0 ? 4 : 0));
                if (i == 0) {
                    text(row[0], bold, 9, MUTED, MARGIN + 8, y);
                }
                text(lines.get(i), regular, 10, TEXT, MARGIN + 8 + labelWidth, y);
                y -= 14;
            }
            y -= 4;
        }
        y -= 10;
    }

    private void heading(String title) throws IOException {
        need(40);
        y -= 10;
        text(title, bold, 12, NAVY, MARGIN, y);
        fill(BLUE, MARGIN, y - 6, 28, 2);
        y -= 22;
    }

    private void bullets(String title, List<String> entries) throws IOException {
        if (entries.isEmpty()) {
            return;
        }
        heading(title);
        for (String entry : entries) {
            List<String> lines = wrap(entry, regular, 10, WIDTH - 14);
            // The first lines kept with the bullet; a long entry continues on the next page.
            need(Math.min(lines.size(), 3) * 14 + 4);
            text("•", regular, 10, BLUE, MARGIN + 2, y);
            for (String lineText : lines) {
                need(14);
                text(lineText, regular, 10, TEXT, MARGIN + 14, y);
                y -= 14;
            }
            y -= 4;
        }
    }

    private void paragraph(String value, PDType0Font font, float size, Color color) throws IOException {
        for (String lineText : wrap(value, font, size, WIDTH)) {
            need(size + 5);
            text(lineText, font, size, color, MARGIN, y);
            y -= size + 4;
        }
        y -= 4;
    }

    private void indented(String value, float indent) throws IOException {
        for (String lineText : wrap(value, regular, 9.5f, WIDTH - indent)) {
            need(14);
            text(lineText, regular, 9.5f, MUTED, MARGIN + indent, y);
            y -= 13;
        }
        y -= 4;
    }

    private static final String[] COLUMNS = {"Action item", "Owner", "Due", "Priority", "Status", "Task"};
    private static final float[] COLUMN_WIDTHS = {185, 85, 62, 52, 56, 55};

    private void itemsTable() throws IOException {
        tableHeader();
        int n = 1;
        for (MinutesDocument.Item item : doc.actionItems()) {
            List<String> title = wrap(n++ + ". " + item.title(), bold, 9, COLUMN_WIDTHS[0] - 8);
            List<String> description = item.description().isBlank() ? List.of()
                    : wrap(item.description(), regular, 8.5f, COLUMN_WIDTHS[0] - 8);
            List<String> owner = wrap(item.owner().isBlank() ? "Unassigned" : item.owner(), regular, 9,
                    COLUMN_WIDTHS[1] - 8);
            float height = Math.max(title.size() * 12 + description.size() * 11, owner.size() * 12) + 12;
            float page = PAGE.getHeight() - 64 - BOTTOM - 20;
            if (y - height < BOTTOM && height <= page) {
                newPage(false);
                tableHeader();
            } else if (y - 40 < BOTTOM) {
                newPage(false);
                tableHeader();
            }
            float top = y;
            float x = MARGIN;
            float ownerY = top - 14;
            for (String lineText : owner) {
                text(lineText, regular, 9, TEXT, x + COLUMN_WIDTHS[0] + 4, ownerY);
                ownerY -= 12;
            }
            x += COLUMN_WIDTHS[0] + COLUMN_WIDTHS[1];
            String[] rest = {item.due().isBlank() ? "—" : item.due(), item.priority(), item.status(),
                item.task().isBlank() ? "—" : item.task()};
            for (int c = 0; c < rest.length; c++) {
                String cell = fit(rest[c], regular, 9, COLUMN_WIDTHS[c + 2] - 8);
                text(cell, regular, 9, TEXT, x + 4, top - 14);
                x += COLUMN_WIDTHS[c + 2];
            }
            // The title and description, line by line: a very long one continues on the next page.
            float rowY = top - 14;
            for (int i = 0; i < title.size() + description.size(); i++) {
                boolean isTitle = i < title.size();
                if (rowY < BOTTOM + 6) {
                    newPage(false);
                    tableHeader();
                    rowY = y - 14;
                    top = y;
                }
                text(isTitle ? title.get(i) : description.get(i - title.size()), isTitle ? bold : regular,
                        isTitle ? 9 : 8.5f, isTitle ? TEXT : MUTED, MARGIN + 4, rowY);
                rowY -= isTitle ? 12 : 11;
            }
            y = Math.min(rowY, Math.min(ownerY, top - 14)) + 2;
            y -= 8;
            line(MARGIN, y, MARGIN + WIDTH, y);
        }
        y -= 10;
    }

    private void tableHeader() throws IOException {
        need(26);
        fill(NAVY, MARGIN, y - 20, WIDTH, 20);
        float x = MARGIN;
        for (int c = 0; c < COLUMNS.length; c++) {
            text(COLUMNS[c], bold, 8.5f, Color.WHITE, x + 4, y - 14);
            x += COLUMN_WIDTHS[c];
        }
        y -= 20;
    }

    // ---------- Drawing ----------

    private void text(String value, PDType0Font font, float size, Color color, float x, float baseline)
            throws IOException {
        out.beginText();
        out.setFont(font, size);
        out.setNonStrokingColor(color);
        out.newLineAtOffset(x, baseline);
        out.showText(clean(value, font).replace('\n', ' '));
        out.endText();
    }

    private void fill(Color color, float x, float bottom, float w, float h) throws IOException {
        out.setNonStrokingColor(color);
        out.addRect(x, bottom, w, h);
        out.fill();
    }

    private void line(float x1, float y1, float x2, float y2) throws IOException {
        out.setStrokingColor(LINE);
        out.setLineWidth(0.7f);
        out.moveTo(x1, y1);
        out.lineTo(x2, y2);
        out.stroke();
    }

    private float width(String value, PDType0Font font, float size) throws IOException {
        return units(clean(value, font).replace('\n', ' '), font) / 1000 * size;
    }

    /** The width of already-cleaned text in font units, glyph by glyph. */
    private float units(String text, PDType0Font font) throws IOException {
        Map<Integer, Float> cache = widths.computeIfAbsent(font, key -> new HashMap<>());
        float total = 0;
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            Float w = cache.get(c);
            if (w == null) {
                w = font.getStringWidth(new String(Character.toChars(c)));
                cache.put(c, w);
            }
            total += w;
        }
        return total;
    }

    /** The text cut to fit, with an ellipsis. */
    private String fit(String value, PDType0Font font, float size, float max) throws IOException {
        String text = clean(value, font).replace('\n', ' ');
        if (units(text, font) / 1000 * size <= max) {
            return text;
        }
        float room = max * 1000 / size - units("…", font);
        StringBuilder kept = new StringBuilder();
        float used = 0;
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            float w = units(new String(Character.toChars(c)), font);
            if (used + w > room) {
                break;
            }
            kept.appendCodePoint(c);
            used += w;
            i += Character.charCount(c);
        }
        return kept + "…";
    }

    /**
     * Lines of at most `max` points, broken at spaces (a word longer than a line is broken where it must
     * be). One pass over the text with each glyph's width: the time is linear in its length.
     */
    private List<String> wrap(String value, PDType0Font font, float size, float max) throws IOException {
        float room = max * 1000 / size;
        float space = units(" ", font);
        List<String> lines = new ArrayList<>();
        for (String paragraph : clean(value, font).split("\n", -1)) {
            StringBuilder line = new StringBuilder();
            float used = 0;
            for (String word : paragraph.split(" ", -1)) {
                float wordWidth = units(word, font);
                float needed = line.isEmpty() ? wordWidth : used + space + wordWidth;
                if (needed <= room) {
                    if (!line.isEmpty()) {
                        line.append(' ');
                    }
                    line.append(word);
                    used = needed;
                    continue;
                }
                if (!line.isEmpty()) {
                    lines.add(line.toString());
                    line.setLength(0);
                    used = 0;
                }
                // The word alone: broken into pieces that fit when it doesn't.
                for (int i = 0; i < word.length(); ) {
                    int c = word.codePointAt(i);
                    float w = units(new String(Character.toChars(c)), font);
                    if (used + w > room && !line.isEmpty()) {
                        lines.add(line.toString());
                        line.setLength(0);
                        used = 0;
                    }
                    line.appendCodePoint(c);
                    used += w;
                    i += Character.charCount(c);
                }
            }
            lines.add(line.toString());
        }
        return lines;
    }

    /** Tabs as spaces, and characters the font can't print as "?". */
    private String clean(String value, PDType0Font font) {
        String text = value == null ? "" : value.replace('\t', ' ');
        StringBuilder result = new StringBuilder(text.length());
        text.codePoints().forEach(c -> {
            if (c == '\n') {
                result.append('\n');
            } else if (Character.isISOControl(c)) {
                result.append(' ');
            } else if (printable.computeIfAbsent(c, code -> canPrint(font, code))) {
                result.appendCodePoint(c);
            } else {
                result.append('?');
            }
        });
        return result.toString();
    }

    private static boolean canPrint(PDType0Font font, int codePoint) {
        try {
            font.encode(new String(Character.toChars(codePoint)));
            return true;
        } catch (IOException | IllegalArgumentException ex) {
            return false;
        }
    }
}
