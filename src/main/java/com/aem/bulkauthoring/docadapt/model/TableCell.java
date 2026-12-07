package com.aem.bulkauthoring.docadapt.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/** One table cell: paragraphs preserved (needed for list items). */
public final class TableCell {

    /** List formatting of one cell paragraph, taken from Word numbering. */
    public enum ListKind {
        NONE,
        BULLET,
        ORDERED
    }

    private final List<FormattedText> paragraphs;
    private final List<ListKind> listKinds;

    public TableCell(List<String> paragraphs) {
        List<FormattedText> formatted = new ArrayList<>();
        if (paragraphs != null) {
            for (String paragraph : paragraphs) {
                formatted.add(FormattedText.plain(paragraph));
            }
        }
        this.paragraphs = Collections.unmodifiableList(formatted);
        this.listKinds = noListKinds(formatted.size());
    }

    public TableCell(List<FormattedText> paragraphs, boolean formatted) {
        this(paragraphs, null, formatted);
    }

    private TableCell(List<FormattedText> paragraphs, List<ListKind> kinds, boolean formatted) {
        this.paragraphs = Collections.unmodifiableList(new ArrayList<>(
                paragraphs == null ? List.of() : paragraphs));
        List<ListKind> copy = new ArrayList<>(kinds == null
                ? noListKinds(this.paragraphs.size()) : kinds);
        while (copy.size() < this.paragraphs.size()) {
            copy.add(ListKind.NONE);
        }
        this.listKinds = Collections.unmodifiableList(copy);
    }

    public static TableCell ofFormatted(List<FormattedText> paragraphs) {
        return new TableCell(paragraphs, true);
    }

    /** Formatted paragraphs with one {@link ListKind} per paragraph (same order). */
    public static TableCell ofFormatted(List<FormattedText> paragraphs, List<ListKind> kinds) {
        return new TableCell(paragraphs, kinds, true);
    }

    public List<String> getParagraphs() {
        return paragraphs.stream()
                .map(FormattedText::plainText)
                .collect(Collectors.toList());
    }

    public List<FormattedText> getFormattedParagraphs() {
        return paragraphs;
    }

    /** List kind per paragraph, aligned with {@link #getFormattedParagraphs()}. */
    public List<ListKind> getListKinds() {
        return listKinds;
    }

    public String joinedText() {
        return paragraphs.stream()
                .map(FormattedText::plainText)
                .collect(Collectors.joining("\n"))
                .trim();
    }

    public FormattedText joinedFormatted() {
        List<FormattedText.Segment> segments = new ArrayList<>();
        boolean first = true;
        for (FormattedText paragraph : paragraphs) {
            if (paragraph.isBlank()) {
                continue;
            }
            if (!first) {
                segments.add(FormattedText.Segment.plain("\n"));
            }
            first = false;
            segments.addAll(paragraph.getSegments());
        }
        return FormattedText.of(segments).trim();
    }

    private static List<ListKind> noListKinds(int size) {
        List<ListKind> kinds = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            kinds.add(ListKind.NONE);
        }
        return Collections.unmodifiableList(kinds);
    }
}
