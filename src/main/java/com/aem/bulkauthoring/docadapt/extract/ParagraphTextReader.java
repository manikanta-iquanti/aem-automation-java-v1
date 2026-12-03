package com.aem.bulkauthoring.docadapt.extract;

import com.aem.bulkauthoring.docadapt.model.FormattedText;
import com.aem.bulkauthoring.docadapt.model.FormattedText.Segment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHyperlink;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.xmlbeans.XmlCursor;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;

import javax.xml.namespace.QName;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a Word paragraph as ordered plain/link segments, including legacy HYPERLINK fields.
 */
public final class ParagraphTextReader {

    private static final String W_NS =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String R_NS =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final Pattern HYPERLINK_URL =
            Pattern.compile("(?i)HYPERLINK\\s+\"([^\"]+)\"");

    private ParagraphTextReader() {
    }

    public static FormattedText read(XWPFParagraph paragraph) {
        if (paragraph == null) {
            return FormattedText.empty();
        }
        CTP ctp = paragraph.getCTP();
        if (ctp == null) {
            return FormattedText.empty();
        }
        XWPFDocument document = paragraph.getDocument();
        List<Segment> segments = new ArrayList<>();
        TextBuf plain = new TextBuf();
        FieldState field = new FieldState();

        try (XmlCursor cursor = ctp.newCursor()) {
            if (!cursor.toFirstChild()) {
                return FormattedText.empty();
            }
            do {
                QName name = cursor.getName();
                if (name == null) {
                    continue;
                }
                String local = name.getLocalPart();
                if ("hyperlink".equals(local)) {
                    plain.flush(segments);
                    appendHyperlinkElement(cursor, document, segments);
                } else if ("r".equals(local)) {
                    walkRun(cursor, plain, segments, field);
                } else if ("fldSimple".equals(local)) {
                    plain.flush(segments);
                    appendFldSimple(cursor, segments);
                }
            } while (cursor.toNextSibling());
        }
        plain.flush(segments);
        if (field.active) {
            field.display.flush(field.chunks);
            appendFieldLink(field, segments);
        }
        return FormattedText.of(segments).trim();
    }

    private static void walkRun(XmlCursor runCursor,
                                TextBuf plain,
                                List<Segment> segments,
                                FieldState field) {
        boolean bold = runIsBold(runCursor);
        try (XmlCursor cursor = runCursor.newCursor()) {
            if (!cursor.toFirstChild()) {
                return;
            }
            do {
                QName name = cursor.getName();
                if (name == null) {
                    continue;
                }
                String local = name.getLocalPart();
                if ("fldChar".equals(local)) {
                    String type = cursor.getAttributeText(new QName(W_NS, "fldCharType"));
                    if ("begin".equals(type)) {
                        plain.flush(segments);
                        field.reset();
                        field.active = true;
                        field.phase = FieldPhase.INSTRUCTION;
                    } else if ("separate".equals(type)) {
                        field.phase = FieldPhase.DISPLAY;
                    } else if ("end".equals(type)) {
                        if (field.active) {
                            field.display.flush(field.chunks);
                            appendFieldLink(field, segments);
                        }
                        field.reset();
                    }
                } else if ("instrText".equals(local) || "delInstrText".equals(local)) {
                    if (field.active && field.phase == FieldPhase.INSTRUCTION) {
                        field.instruction.append(textValue(cursor));
                    }
                } else if ("t".equals(local)) {
                    appendText(textValue(cursor), bold, plain, segments, field);
                } else if ("tab".equals(local)) {
                    appendText("\t", bold, plain, segments, field);
                } else if ("br".equals(local) || "cr".equals(local)) {
                    appendText("\n", bold, plain, segments, field);
                }
            } while (cursor.toNextSibling());
        }
    }

    private static void appendText(String text,
                                   boolean bold,
                                   TextBuf plain,
                                   List<Segment> segments,
                                   FieldState field) {
        if (field.active && field.phase == FieldPhase.DISPLAY) {
            field.display.append(text, bold, field.chunks);
        } else if (!field.active) {
            plain.append(text, bold, segments);
        }
    }

    /** Direct run bold ({@code w:b}). A missing or true value counts; {@code 0}/{@code false} does not. */
    private static boolean runIsBold(XmlCursor runCursor) {
        try (XmlCursor cursor = runCursor.newCursor()) {
            if (!cursor.toFirstChild()) {
                return false;
            }
            do {
                QName name = cursor.getName();
                if (name != null && "rPr".equals(name.getLocalPart()) && rPrIsBold(cursor)) {
                    return true;
                }
            } while (cursor.toNextSibling());
        }
        return false;
    }

    private static boolean rPrIsBold(XmlCursor rPr) {
        try (XmlCursor cursor = rPr.newCursor()) {
            if (!cursor.toFirstChild()) {
                return false;
            }
            do {
                QName name = cursor.getName();
                if (name != null && "b".equals(name.getLocalPart())) {
                    String val = cursor.getAttributeText(new QName(W_NS, "val"));
                    return val == null
                            || !(val.equals("0") || val.equalsIgnoreCase("false") || val.equalsIgnoreCase("off"));
                }
            } while (cursor.toNextSibling());
        }
        return false;
    }

    private static void appendHyperlinkElement(XmlCursor hyperlinkCursor,
                                               XWPFDocument document,
                                               List<Segment> segments) {
        String rid = hyperlinkCursor.getAttributeText(new QName(R_NS, "id"));
        String href = resolveExternalUrl(document, rid);
        appendChildRuns(hyperlinkCursor, segments,
                href != null && FormattedText.isSafeHref(href) ? href.trim() : null);
    }

    private static void appendFldSimple(XmlCursor fldCursor, List<Segment> segments) {
        String instr = fldCursor.getAttributeText(new QName(W_NS, "instr"));
        if (instr == null) {
            instr = "";
        }
        String href = extractHyperlinkUrl(instr);
        appendChildRuns(fldCursor, segments,
                href != null && FormattedText.isSafeHref(href) ? href.trim() : null);
    }

    /** Runs directly under a hyperlink or simple field, keeping each run's bold. */
    private static void appendChildRuns(XmlCursor container, List<Segment> segments, String href) {
        TextBuf buf = new TextBuf();
        buf.href = href;
        boolean sawRun = false;
        try (XmlCursor cursor = container.newCursor()) {
            if (!cursor.toFirstChild()) {
                return;
            }
            do {
                QName name = cursor.getName();
                if (name == null || !"r".equals(name.getLocalPart())) {
                    continue;
                }
                sawRun = true;
                buf.append(inlineText(cursor), runIsBold(cursor), segments);
            } while (cursor.toNextSibling());
        }
        buf.flush(segments);
        if (!sawRun) {
            String text = collectDescendantText(container);
            if (!text.isEmpty()) {
                segments.add(href == null ? Segment.plain(text) : Segment.link(text, href));
            }
        }
    }

    private static String inlineText(XmlCursor runCursor) {
        StringBuilder sb = new StringBuilder();
        try (XmlCursor cursor = runCursor.newCursor()) {
            if (!cursor.toFirstChild()) {
                return "";
            }
            do {
                QName name = cursor.getName();
                if (name == null) {
                    continue;
                }
                String local = name.getLocalPart();
                if ("t".equals(local)) {
                    sb.append(textValue(cursor));
                } else if ("tab".equals(local)) {
                    sb.append('\t');
                } else if ("br".equals(local) || "cr".equals(local)) {
                    sb.append('\n');
                }
            } while (cursor.toNextSibling());
        }
        return sb.toString();
    }

    private static void appendFieldLink(FieldState field, List<Segment> segments) {
        String href = extractHyperlinkUrl(field.instruction.toString());
        boolean linked = href != null && FormattedText.isSafeHref(href);
        for (Segment chunk : field.chunks) {
            segments.add(linked
                    ? Segment.styled(chunk.getText(), href.trim(), chunk.isBold())
                    : chunk);
        }
    }

    private static String resolveExternalUrl(XWPFDocument document, String rid) {
        if (document == null || rid == null || rid.isBlank()) {
            return null;
        }
        XWPFHyperlink link = document.getHyperlinkByID(rid);
        if (link == null) {
            return null;
        }
        return link.getURL();
    }

    private static String extractHyperlinkUrl(String instruction) {
        if (instruction == null || instruction.isBlank()) {
            return null;
        }
        Matcher matcher = HYPERLINK_URL.matcher(instruction.trim());
        if (!matcher.find()) {
            String upper = instruction.toUpperCase(Locale.ROOT);
            if (!upper.contains("HYPERLINK")) {
                return null;
            }
            return null;
        }
        return matcher.group(1);
    }

    private static String collectDescendantText(XmlCursor start) {
        StringBuilder sb = new StringBuilder();
        try (XmlCursor cursor = start.newCursor()) {
            cursor.selectPath("declare namespace w='" + W_NS + "'; .//w:t");
            while (cursor.toNextSelection()) {
                sb.append(textValue(cursor));
            }
        }
        return sb.toString();
    }

    private static String textValue(XmlCursor cursor) {
        String value = cursor.getTextValue();
        return value == null ? "" : value;
    }

    /** Accumulates text and flushes a segment when the bold flag changes. */
    private static final class TextBuf {
        private final StringBuilder text = new StringBuilder();
        private boolean bold;
        private boolean open;
        /** Applied to flushed segments. Null keeps the text unlinked. */
        private String href;

        void append(String value, boolean valueBold, List<Segment> out) {
            if (value == null || value.isEmpty()) {
                return;
            }
            if (open && this.bold != valueBold) {
                flush(out);
            }
            this.bold = valueBold;
            open = true;
            text.append(value);
        }

        void flush(List<Segment> out) {
            if (text.length() == 0) {
                open = false;
                return;
            }
            out.add(Segment.styled(text.toString(), href, bold));
            text.setLength(0);
            open = false;
        }

        void clear() {
            text.setLength(0);
            open = false;
            bold = false;
            href = null;
        }
    }

    private enum FieldPhase {
        INSTRUCTION,
        DISPLAY
    }

    private static final class FieldState {
        boolean active;
        FieldPhase phase = FieldPhase.INSTRUCTION;
        final StringBuilder instruction = new StringBuilder();
        final TextBuf display = new TextBuf();
        final List<Segment> chunks = new ArrayList<>();

        void reset() {
            active = false;
            phase = FieldPhase.INSTRUCTION;
            instruction.setLength(0);
            display.clear();
            chunks.clear();
        }
    }
}
