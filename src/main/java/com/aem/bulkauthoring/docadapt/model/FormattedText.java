package com.aem.bulkauthoring.docadapt.model;

import com.aem.bulkauthoring.docadapt.content.DocTexts;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Ordered plain and linked text segments from a Word paragraph. */
public final class FormattedText {

    private final List<Segment> segments;

    private FormattedText(List<Segment> segments) {
        this.segments = Collections.unmodifiableList(new ArrayList<>(
                segments == null ? List.of() : segments));
    }

    public static FormattedText empty() {
        return new FormattedText(List.of());
    }

    public static FormattedText plain(String text) {
        if (text == null || text.isEmpty()) {
            return empty();
        }
        return new FormattedText(List.of(Segment.plain(text)));
    }

    public static FormattedText of(List<Segment> segments) {
        if (segments == null || segments.isEmpty()) {
            return empty();
        }
        List<Segment> merged = new ArrayList<>();
        for (Segment segment : segments) {
            if (segment == null || segment.getText().isEmpty()) {
                continue;
            }
            if (merged.isEmpty()) {
                merged.add(segment);
                continue;
            }
            Segment last = merged.get(merged.size() - 1);
            if (Objects.equals(last.getHref(), segment.getHref()) && last.isBold() == segment.isBold()) {
                merged.set(merged.size() - 1,
                        new Segment(last.getText() + segment.getText(), last.getHref(), last.isBold()));
            } else {
                merged.add(segment);
            }
        }
        return new FormattedText(merged);
    }

    public List<Segment> getSegments() {
        return segments;
    }

    public boolean isBlank() {
        return plainText().isBlank();
    }

    public String plainText() {
        StringBuilder sb = new StringBuilder();
        for (Segment segment : segments) {
            sb.append(segment.getText());
        }
        return sb.toString();
    }

    /**
     * Inner HTML for the paragraph content (no wrapper tag). Text and hrefs are escaped.
     * Unsafe or blank hrefs render as plain escaped text.
     */
    public String toHtml() {
        return toHtml(false);
    }

    /**
     * @param boldMarkup when true, runs that were bold in the source are wrapped in {@code <b>}.
     *                   Only the usb-component-form recipe turns this on.
     */
    public String toHtml(boolean boldMarkup) {
        StringBuilder sb = new StringBuilder();
        for (Segment segment : segments) {
            String text = DocTexts.escapeXml(segment.getText());
            String href = segment.getHref();
            if (boldMarkup && segment.isBold()) {
                text = "<b>" + text + "</b>";
            }
            if (href != null && (isSafeHref(href) || isRootRelativeHref(href))) {
                sb.append("<a href=\"").append(DocTexts.escapeXml(href.trim())).append("\">")
                        .append(text)
                        .append("</a>");
            } else {
                sb.append(text);
            }
        }
        return sb.toString();
    }

    public FormattedText trim() {
        String plain = plainText();
        int start = 0;
        int end = plain.length();
        while (start < end && Character.isWhitespace(plain.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(plain.charAt(end - 1))) {
            end--;
        }
        if (start == 0 && end == plain.length()) {
            return this;
        }
        if (start >= end) {
            return empty();
        }
        return slice(start, end);
    }

    /** Inclusive-exclusive slice over the concatenated plain text. */
    public FormattedText slice(int start, int end) {
        if (start >= end) {
            return empty();
        }
        List<Segment> out = new ArrayList<>();
        int cursor = 0;
        for (Segment segment : segments) {
            int segStart = cursor;
            int segEnd = cursor + segment.getText().length();
            cursor = segEnd;
            int from = Math.max(start, segStart);
            int to = Math.min(end, segEnd);
            if (from >= to) {
                continue;
            }
            String piece = segment.getText().substring(from - segStart, to - segStart);
            out.add(new Segment(piece, segment.getHref(), segment.isBold()));
        }
        return of(out);
    }

    /**
     * The same segments with every link href passed through {@code mapper} (null or blank
     * results turn the link into plain text). Used by recipes to rewrite link targets.
     */
    public FormattedText mapHrefs(java.util.function.UnaryOperator<String> mapper) {
        List<Segment> out = new ArrayList<>();
        for (Segment segment : segments) {
            String href = segment.getHref();
            out.add(href == null ? segment
                    : new Segment(segment.getText(), mapper.apply(href), segment.isBold()));
        }
        return of(out);
    }

    /** Same text and bold, with every segment pointing at {@code href}. */
    public FormattedText withHref(String href) {
        List<Segment> out = new ArrayList<>();
        for (Segment segment : segments) {
            out.add(new Segment(segment.getText(), href, segment.isBold()));
        }
        return of(out);
    }

    /**
     * Site-root relative target such as {@code /business-banking/x.html}. Accepted when
     * rendering (recipes produce these on purpose) but not when reading source documents.
     */
    public static boolean isRootRelativeHref(String href) {
        if (href == null) {
            return false;
        }
        String h = href.trim();
        return h.startsWith("/") && !h.startsWith("//");
    }

    public static boolean isSafeHref(String href) {
        if (href == null || href.isBlank()) {
            return false;
        }
        String lower = href.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("http://")
                || lower.startsWith("https://")
                || lower.startsWith("mailto:");
    }

    public static final class Segment {
        private final String text;
        private final String href;
        private final boolean bold;

        private Segment(String text, String href) {
            this(text, href, false);
        }

        private Segment(String text, String href, boolean bold) {
            this.text = text == null ? "" : text;
            this.href = href;
            this.bold = bold;
        }

        public static Segment plain(String text) {
            return new Segment(text, null, false);
        }

        public static Segment link(String text, String href) {
            return new Segment(text, href, false);
        }

        public static Segment styled(String text, String href, boolean bold) {
            return new Segment(text, href, bold);
        }

        public String getText() {
            return text;
        }

        public String getHref() {
            return href;
        }

        public boolean isBold() {
            return bold;
        }
    }
}
