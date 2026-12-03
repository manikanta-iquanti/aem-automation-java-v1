package com.aem.bulkauthoring.docadapt.recipe;

import com.aem.bulkauthoring.docadapt.bind.BindingEngine;
import com.aem.bulkauthoring.docadapt.content.ContentDocument;
import com.aem.bulkauthoring.docadapt.content.ContentUnit;
import com.aem.bulkauthoring.docadapt.content.DocTexts;
import com.aem.bulkauthoring.docadapt.content.ReadingTime;
import com.aem.bulkauthoring.docadapt.model.DocBlock;
import com.aem.bulkauthoring.docadapt.model.FormattedText;
import com.aem.bulkauthoring.docadapt.model.NormalizedDocument;
import com.aem.bulkauthoring.docadapt.model.ParagraphBlock;
import com.aem.bulkauthoring.docadapt.model.TableBlock;
import com.aem.bulkauthoring.docadapt.model.TableCell;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * USB publishing documents organised as "Component N: ..." sections, each followed by an
 * Element/Content table. Currently reads:
 * <ul>
 *   <li>page title and URL name: the "Page title" row of the "Meta-descriptions" table (text
 *       before the first {@code |}); falls back to the first text paragraph below the logo;</li>
 *   <li>Component 1: the {@code H1} and {@code Image} rows;</li>
 *   <li>Component 2 (Key Finding): the {@code Unordered list} row, one bullet per paragraph;</li>
 *   <li>Component 3 (Article): one section per {@code H2} (one textmodule each). Rows after
 *       the "Final takeaways" {@code H2} become takeaway items instead;</li>
 *   <li>FAQs: each {@code Accordion title} row, then the following {@code P text} row.</li>
 * </ul>
 * Values are exposed as named fields on the {@link ContentDocument}.
 */
public final class UsbComponentFormRecipe implements SourceRecipe {

    static final String ID = "usb-component-form";

    private static final Pattern COMPONENT_1 = Pattern.compile("(?i)^component\\s*1\\b.*");
    private static final Pattern COMPONENT_2_KEY_FINDING =
            Pattern.compile("(?i)^component\\s*2\\b.*key\\s*finding.*");
    private static final Pattern H1_ELEMENT = Pattern.compile("(?i)^h\\s*1\\b.*");
    private static final Pattern IMAGE_ELEMENT = Pattern.compile("(?i)^image\\b.*");
    private static final Pattern UNORDERED_ELEMENT = Pattern.compile("(?i)^(unordered\\s*list|ul)\\b.*");
    private static final Pattern PAGE_TITLE_ELEMENT = Pattern.compile("(?i)^page\\s*title\\b.*");
    private static final Pattern URL_HOST = Pattern.compile("^https?://[^/]+");
    private static final Pattern COMPONENT_3 = Pattern.compile("(?i)^component\\s*3\\b.*");
    private static final Pattern ANY_COMPONENT = Pattern.compile("(?i)^component\\s*\\d+\\b.*");
    /** Element labels that start a new FAQ item (the accordion trigger text). */
    private static final Set<String> FAQ_TITLE_LABELS = Set.of("accordiontitle", "accordiontext", "h3");
    private static final Pattern FAQ_HEADING = Pattern.compile("(?i)^faqs?\\b.*");
    private static final Pattern PAGE_DESCRIPTION_ELEMENT =
            Pattern.compile("(?i)^page\\s*description\\b.*");
    private static final Pattern CANONICAL_URL_ELEMENT =
            Pattern.compile("(?i)^canonical\\s*url\\b.*");
    private static final Pattern INTERNAL_LINKING_TITLE =
            Pattern.compile("(?i)^internal\\s*linking\\b.*");
    private static final Pattern EACH_ITEM_LABEL =
            Pattern.compile("(?i)^each\\s+list\\s+item\\b.*");
    /** Field holding the HTML of column N (1-based) of the internal links block. */
    static final String INTERNAL_LINKS_COLUMN = BindingEngine.INTERNAL_LINKS_COLUMN;
    /** Field holding the styled content block {@code count} value for the used columns. */
    static final String INTERNAL_LINKS_COUNT = BindingEngine.INTERNAL_LINKS_COUNT;
    private static final int MAX_LINK_COLUMNS = 3;
    private static final String[] COLUMN_COUNT_VALUES = {"1-oneup", "2-twoup", "3-threeup"};
    private static final Pattern HEADING_LABEL = Pattern.compile("^h([1-6])$");

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int score(NormalizedDocument doc) {
        List<DocBlock> blocks = doc.getBlocks();
        boolean c1 = tableAfterHeading(blocks, COMPONENT_1) != null;
        boolean c2 = tableAfterHeading(blocks, COMPONENT_2_KEY_FINDING) != null;
        return c1 && c2 ? 200 : 0;
    }

    @Override
    public ContentDocument extract(NormalizedDocument doc) {
        List<DocBlock> blocks = doc.getBlocks();
        String title = DocTexts.pageTitleBeforePipe(findPageTitle(blocks));
        if (title.isEmpty()) {
            title = findTitle(blocks);
        }

        Map<String, String> fields = new LinkedHashMap<>();

        TableBlock component1 = tableAfterHeading(blocks, COMPONENT_1);
        if (component1 != null) {
            TableCell h1 = cellFor(component1, H1_ELEMENT);
            if (h1 != null && !h1.joinedFormatted().isBlank()) {
                fields.put("headlineHtml",
                        ContentUnit.heading(1, relative(h1.joinedFormatted())).inlineBold().toHtml());
            }
            TableCell image = cellFor(component1, IMAGE_ELEMENT);
            if (image != null) {
                String path = firstNonBlank(image);
                if (!path.isEmpty()) {
                    fields.put("imagePath", URL_HOST.matcher(path).replaceFirst(""));
                }
            }
        }

        TableBlock component2 = tableAfterHeading(blocks, COMPONENT_2_KEY_FINDING);
        if (component2 != null) {
            TableCell list = cellFor(component2, UNORDERED_ELEMENT);
            if (list != null) {
                int n = 0;
                for (FormattedText p : paragraphs(list)) {
                    FormattedText trimmed = p.trim();
                    if (trimmed.isBlank()) {
                        continue;
                    }
                    n++;
                    fields.put("bullet:" + n, ContentUnit.paragraph(trimmed).inlineBold().toHtml());
                }
            }
        }

        Article article = extractArticle(blocks);
        if (!article.takeawaysHeadingHtml.isEmpty()) {
            fields.put("takeawaysHeadingHtml", article.takeawaysHeadingHtml);
        }
        for (int i = 0; i < article.takeaways.size(); i++) {
            fields.put("takeaway:" + (i + 1), article.takeaways.get(i));
        }

        extractFaqs(blocks, fields);
        extractInternalLinks(blocks, fields);

        String canonical = relativeHref(findMetaValue(blocks, CANONICAL_URL_ELEMENT));
        if (canonical != null && !canonical.isBlank()) {
            fields.put("canonicalUrl", canonical.trim());
        }
        fields.put("blogReadTime", ReadingTime.label(readableText(article, fields)));

        String pageName = DocTexts.pageNameFromTitle(title);
        return new ContentDocument(ID, title, article.units, pageName,
                findMetaValue(blocks, PAGE_DESCRIPTION_ELEMENT), fields);
    }

    /** Everything a reader sees in the body: key finding, article, takeaways and FAQs. */
    private static String readableText(Article article, Map<String, String> fields) {
        StringBuilder sb = new StringBuilder();
        for (ContentUnit unit : article.units) {
            sb.append(unit.toHtml()).append(' ');
        }
        for (Map.Entry<String, String> e : fields.entrySet()) {
            String key = e.getKey();
            if (key.startsWith("bullet:") || key.startsWith("takeaway:")
                    || key.startsWith("faqTitle:") || key.startsWith("faqBody:")) {
                sb.append(e.getValue()).append(' ');
            }
        }
        return sb.toString();
    }

    /**
     * Component 3 (Article). Every table between the "Component 3" heading and the next
     * "Component N" heading is read as one stream of rows; text outside those tables is ignored.
     * Each {@code H2} starts a new section (one textmodule). Rows with a blank or P-text Element
     * continue the current section. Content before the first H2 is section 1. The
     * "Final takeaways" {@code H2} ends the article text: its list items become takeaways.
     */
    private static Article extractArticle(List<DocBlock> blocks) {
        ArticleReader reader = new ArticleReader();
        for (TableBlock table : articleTables(blocks)) {
            for (List<TableCell> row : table.getRows()) {
                reader.row(row);
            }
        }
        return reader.finish();
    }

    /** Tables from the "Component 3" heading up to the next "Component N" heading, in order. */
    private static List<TableBlock> articleTables(List<DocBlock> blocks) {
        return tablesAfterHeading(blocks, COMPONENT_3);
    }

    /**
     * The FAQs table: {@code Accordion title} (or {@code Accordion text} / {@code H3}) then
     * {@code P text}, repeating.
     * Titles are plain text ({@code faqTitle:N}); bodies are HTML ({@code faqBody:N}).
     * A blank Element cell continues the current answer. The section {@code H2} is not an item.
     */
    private static void extractFaqs(List<DocBlock> blocks, Map<String, String> fields) {
        int n = 0;
        StringBuilder body = new StringBuilder();
        for (TableBlock table : tablesAfterHeading(blocks, FAQ_HEADING)) {
            for (List<TableCell> row : table.getRows()) {
                if (row.size() < 2) {
                    continue;
                }
                String label = normalizeLabel(row.get(0).joinedText());
                if ("element".equals(label)) {
                    continue;
                }
                if (FAQ_TITLE_LABELS.contains(label)) {
                    flushFaqBody(fields, n, body);
                    n++;
                    String titleText = firstNonBlank(row.get(1));
                    if (!titleText.isEmpty()) {
                        fields.put("faqTitle:" + n, titleText);
                    }
                } else if (isFaqBodyLabel(label)) {
                    if (n == 0) {
                        continue;
                    }
                    String html = cellHtml(row.get(1));
                    if (html.isEmpty()) {
                        continue;
                    }
                    if (body.length() > 0) {
                        body.append('\n');
                    }
                    body.append(html);
                }
            }
        }
        flushFaqBody(fields, n, body);
    }

    /**
     * Any row after an FAQ question is part of its answer ("P text", a list, a blank continuation
     * row, ...). Only section headings and non-text elements are skipped.
     */
    private static boolean isFaqBodyLabel(String label) {
        return !label.matches("h[12]") && !label.startsWith("image")
                && !label.startsWith("link") && !label.startsWith("button")
                && !label.startsWith("cta");
    }

    private static void flushFaqBody(Map<String, String> fields, int n, StringBuilder body) {
        if (n > 0 && body.length() > 0) {
            fields.put("faqBody:" + n, body.toString());
        }
        body.setLength(0);
    }

    /** Paragraphs and Word lists in one cell, as HTML blocks separated by newlines. */
    private static String cellHtml(TableCell content) {
        StringBuilder sb = new StringBuilder();
        List<FormattedText> listBuf = new ArrayList<>();
        boolean listOrdered = false;
        List<FormattedText> paras = paragraphs(content);
        List<TableCell.ListKind> kinds = content.getListKinds();
        for (int i = 0; i < paras.size(); i++) {
            FormattedText p = paras.get(i).trim();
            if (p.isBlank()) {
                continue;
            }
            TableCell.ListKind kind = kinds.get(i);
            if (kind == TableCell.ListKind.NONE) {
                appendList(sb, listBuf, listOrdered);
                appendBlock(sb, ContentUnit.paragraph(p).inlineBold().toHtml());
            } else {
                boolean ordered = kind == TableCell.ListKind.ORDERED;
                if (!listBuf.isEmpty() && ordered != listOrdered) {
                    appendList(sb, listBuf, listOrdered);
                }
                listOrdered = ordered;
                listBuf.add(p);
            }
        }
        appendList(sb, listBuf, listOrdered);
        return sb.toString();
    }

    private static void appendList(StringBuilder sb, List<FormattedText> buf, boolean ordered) {
        if (buf.isEmpty()) {
            return;
        }
        appendBlock(sb, ContentUnit.listFormatted(ordered, new ArrayList<>(buf)).inlineBold().toHtml());
        buf.clear();
    }

    private static void appendBlock(StringBuilder sb, String html) {
        if (html == null || html.isBlank()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append('\n');
        }
        sb.append(html);
    }

    /** Tables from a heading paragraph up to the next "Component N" heading, in order. */
    private static List<TableBlock> tablesAfterHeading(List<DocBlock> blocks, Pattern heading) {
        List<TableBlock> out = new ArrayList<>();
        boolean inside = false;
        for (DocBlock block : blocks) {
            if (block instanceof ParagraphBlock) {
                String text = ((ParagraphBlock) block).getText();
                String t = text == null ? "" : text.trim();
                if (!inside && heading.matcher(t).matches()) {
                    inside = true;
                } else if (inside && ANY_COMPONENT.matcher(t).matches()) {
                    break;
                }
            } else if (inside && block instanceof TableBlock) {
                out.add((TableBlock) block);
            }
        }
        return out;
    }

    /** usbank.com page links become site-relative so one page works on uat, stage and prod. */
    private static final Pattern SITE_HOST =
            Pattern.compile("(?i)^https?://(www\\.)?usbank\\.com(?=[/?#]|$)");

    static String relativeHref(String href) {
        if (href == null) {
            return null;
        }
        String h = href.trim();
        Matcher m = SITE_HOST.matcher(h);
        if (!m.find()) {
            return href;
        }
        String rest = h.substring(m.end());
        return rest.startsWith("/") ? rest : "/" + rest;
    }

    private static FormattedText relative(FormattedText text) {
        return text.mapHrefs(UsbComponentFormRecipe::relativeHref);
    }

    /** Formatted paragraphs of a cell with site links made relative. */
    private static List<FormattedText> paragraphs(TableCell cell) {
        List<FormattedText> out = new ArrayList<>();
        for (FormattedText p : cell.getFormattedParagraphs()) {
            out.add(relative(p));
        }
        return out;
    }

    /** Lower-case, letters and digits only: "P-text", "P text " and "p-text" all become "ptext". */
    private static String normalizeLabel(String text) {
        if (text == null) {
            return "";
        }
        return text.replace('\u00a0', ' ').toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static boolean isFinalTakeaways(String text) {
        return text != null && text.toLowerCase(Locale.ROOT).contains("final takeaways");
    }

    private static final class Article {
        final List<ContentUnit> units = new ArrayList<>();
        String takeawaysHeadingHtml = "";
        final List<String> takeaways = new ArrayList<>();
    }

    /** Walks Component 3 rows in order, keeping the current section and list buffer. */
    private static final class ArticleReader {
        final Article out = new Article();
        int section;
        boolean takeawaysMode;
        final List<FormattedText> listBuf = new ArrayList<>();
        boolean listOrdered;
        final List<FormattedText> takeawayItems = new ArrayList<>();
        final List<FormattedText> takeawayParas = new ArrayList<>();

        void row(List<TableCell> row) {
            if (row.size() < 2) {
                return;
            }
            String label = normalizeLabel(row.get(0).joinedText());
            if ("element".equals(label)) {
                return; // Element/Content header repeated at the top of each page
            }
            TableCell content = row.get(1);
            Matcher h = HEADING_LABEL.matcher(label);
            if (h.matches()) {
                heading(Integer.parseInt(h.group(1)), relative(content.joinedFormatted()).trim());
            } else if (label.isEmpty() || "ptext".equals(label)) {
                body(content);
            }
            // Other element types (images, links, ...) are not part of the text modules.
        }

        private void heading(int level, FormattedText text) {
            flushList();
            if (text.isBlank()) {
                return;
            }
            if (level == 2 && isFinalTakeaways(text.plainText())) {
                takeawaysMode = true;
                out.takeawaysHeadingHtml = ContentUnit.heading(2, text).inlineBold().toHtml();
                return;
            }
            if (takeawaysMode) {
                return;
            }
            if (level == 2) {
                section++;
            }
            ensureSection();
            out.units.add(articleHeading(level, text).inlineBold().inSection(section));
        }

        /** H2 and H3 in text modules carry the site's heading spans; other levels stay plain. */
        private ContentUnit articleHeading(int level, FormattedText text) {
            if (level == 2) {
                return ContentUnit.styledHeading(2, text, "medium");
            }
            if (level == 3) {
                return ContentUnit.styledHeading(3, text, "small");
            }
            return ContentUnit.heading(level, text);
        }

        private void body(TableCell content) {
            List<FormattedText> paras = paragraphs(content);
            List<TableCell.ListKind> kinds = content.getListKinds();
            for (int i = 0; i < paras.size(); i++) {
                FormattedText p = paras.get(i).trim();
                if (p.isBlank()) {
                    continue;
                }
                TableCell.ListKind kind = kinds.get(i);
                if (takeawaysMode) {
                    if (kind == TableCell.ListKind.NONE) {
                        takeawayParas.add(p);
                    } else {
                        takeawayItems.add(p);
                    }
                    continue;
                }
                ensureSection();
                if (kind == TableCell.ListKind.NONE) {
                    flushList();
                    out.units.add(ContentUnit.paragraph(p).inlineBold().inSection(section));
                } else {
                    boolean ordered = kind == TableCell.ListKind.ORDERED;
                    if (!listBuf.isEmpty() && ordered != listOrdered) {
                        flushList();
                    }
                    listOrdered = ordered;
                    listBuf.add(p);
                }
            }
        }

        private void ensureSection() {
            if (section == 0) {
                section = 1;
            }
        }

        private void flushList() {
            if (listBuf.isEmpty()) {
                return;
            }
            out.units.add(ContentUnit.listFormatted(listOrdered, new ArrayList<>(listBuf))
                    .inlineBold().inSection(section));
            listBuf.clear();
        }

        Article finish() {
            flushList();
            // Takeaways are the list items under the final H2; plain paragraphs only if none.
            List<FormattedText> items = takeawayItems.isEmpty() ? takeawayParas : takeawayItems;
            for (FormattedText item : items) {
                out.takeaways.add(ContentUnit.paragraph(item).inlineBold().toHtml());
            }
            return out;
        }
    }

    /**
     * "Internal Linking Component" table: the {@code Unordered list} row has the link texts in
     * column 2 and, under "Each list item is a link:", the hrefs in column 4 (one per item, in
     * order). Links are split over at most {@value #MAX_LINK_COLUMNS} columns as evenly as
     * possible (earlier columns take the extras) and stored as one HTML block per column.
     */
    private static void extractInternalLinks(List<DocBlock> blocks, Map<String, String> fields) {
        for (DocBlock block : blocks) {
            if (!(block instanceof TableBlock)) {
                continue;
            }
            TableBlock table = (TableBlock) block;
            if (table.getRows().isEmpty() || table.getRows().get(0).isEmpty()
                    || !INTERNAL_LINKING_TITLE.matcher(
                            table.getRows().get(0).get(0).joinedText().trim()).matches()) {
                continue;
            }
            List<String> links = internalLinks(table);
            if (links.isEmpty()) {
                return;
            }
            int columns = Math.min(MAX_LINK_COLUMNS, links.size());
            int base = links.size() / columns;
            int extra = links.size() % columns;
            int next = 0;
            for (int c = 0; c < columns; c++) {
                int size = base + (c < extra ? 1 : 0);
                fields.put(INTERNAL_LINKS_COLUMN + (c + 1),
                        "<p>" + String.join("<br>\n", links.subList(next, next + size)) + "</p>");
                next += size;
            }
            fields.put(INTERNAL_LINKS_COUNT, COLUMN_COUNT_VALUES[columns - 1]);
            return;
        }
    }

    /** One {@code <a href>text</a>} (or plain text when no href is found) per list item. */
    private static List<String> internalLinks(TableBlock table) {
        List<String> out = new ArrayList<>();
        for (List<TableCell> row : table.getRows()) {
            if (row.size() < 2 || !UNORDERED_ELEMENT.matcher(
                    row.get(0).joinedText().replace('\u00a0', ' ').trim()).matches()) {
                continue;
            }
            List<FormattedText> hrefParas = new ArrayList<>();
            if (row.size() >= 4) {
                for (FormattedText p : paragraphs(row.get(3))) {
                    if (!p.isBlank() && !EACH_ITEM_LABEL.matcher(p.plainText().trim()).matches()) {
                        hrefParas.add(p.trim());
                    }
                }
            }
            int index = 0;
            for (FormattedText item : paragraphs(row.get(1))) {
                FormattedText trimmed = item.trim();
                String text = trimmed.plainText().replace('\u00a0', ' ').trim();
                if (text.isEmpty()) {
                    continue;
                }
                String href = hrefFor(text, index, hrefParas);
                index++;
                out.add(href == null ? trimmed.toHtml(true) : trimmed.withHref(href).toHtml(true));
            }
            break;
        }
        return out;
    }

    /** Href of the paragraph with the same text, else the one at the same position. */
    private static String hrefFor(String text, int index, List<FormattedText> hrefParas) {
        String wanted = normalizeLabel(text);
        for (FormattedText p : hrefParas) {
            if (normalizeLabel(p.plainText()).equals(wanted) && firstHref(p) != null) {
                return firstHref(p);
            }
        }
        return index < hrefParas.size() ? firstHref(hrefParas.get(index)) : null;
    }

    private static String firstHref(FormattedText p) {
        for (FormattedText.Segment segment : p.getSegments()) {
            if (segment.getHref() != null && !segment.getHref().isBlank()) {
                return segment.getHref();
            }
        }
        return null;
    }

    /**
     * Raw "Page title" value from the "Meta-descriptions and AEM information" table
     * (header {@code Info type | Content}); empty when absent.
     */
    private static String findPageTitle(List<DocBlock> blocks) {
        return findMetaValue(blocks, PAGE_TITLE_ELEMENT);
    }

    /** Value (column 2, first non-blank paragraph) of a row of the meta-descriptions table. */
    private static String findMetaValue(List<DocBlock> blocks, Pattern element) {
        for (DocBlock block : blocks) {
            if (!(block instanceof TableBlock)) {
                continue;
            }
            TableBlock table = (TableBlock) block;
            if (table.getRows().isEmpty() || table.getRows().get(0).isEmpty()
                    || !DocTexts.containsIgnoreCase(
                            table.getRows().get(0).get(0).joinedText(), "Info type")) {
                continue;
            }
            TableCell cell = cellFor(table, element);
            if (cell != null) {
                String value = firstNonBlank(cell);
                if (!value.isEmpty()) {
                    return value;
                }
            }
        }
        return "";
    }

    /** Fallback: first paragraph before the first table that contains letters (skips the logo line). */
    private static String findTitle(List<DocBlock> blocks) {
        for (DocBlock block : blocks) {
            if (block instanceof TableBlock) {
                break;
            }
            if (block instanceof ParagraphBlock) {
                String text = ((ParagraphBlock) block).getText();
                if (text != null && text.chars().anyMatch(Character::isLetterOrDigit)) {
                    return text.trim();
                }
            }
        }
        return "";
    }

    private static TableBlock tableAfterHeading(List<DocBlock> blocks, Pattern heading) {
        for (int i = 0; i < blocks.size(); i++) {
            DocBlock block = blocks.get(i);
            if (!(block instanceof ParagraphBlock)) {
                continue;
            }
            String text = ((ParagraphBlock) block).getText();
            if (text == null || !heading.matcher(text.trim()).matches()) {
                continue;
            }
            for (int j = i + 1; j < blocks.size(); j++) {
                DocBlock next = blocks.get(j);
                if (next instanceof TableBlock) {
                    return (TableBlock) next;
                }
                if (next instanceof ParagraphBlock
                        && !((ParagraphBlock) next).getText().isBlank()) {
                    break;
                }
            }
        }
        return null;
    }

    /** Content cell (column 2) of the first row whose first column matches the element. */
    private static TableCell cellFor(TableBlock table, Pattern element) {
        for (List<TableCell> row : table.getRows()) {
            if (row.size() < 2) {
                continue;
            }
            String label = row.get(0).joinedText().replace('\u00a0', ' ').trim();
            if (element.matcher(label).matches()) {
                return row.get(1);
            }
        }
        return null;
    }

    private static String firstNonBlank(TableCell cell) {
        for (FormattedText p : cell.getFormattedParagraphs()) {
            String text = p.plainText().replace('\u00a0', ' ').trim();
            if (!text.isEmpty()) {
                return text;
            }
        }
        return "";
    }
}
