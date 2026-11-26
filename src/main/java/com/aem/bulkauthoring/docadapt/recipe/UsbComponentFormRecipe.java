package com.aem.bulkauthoring.docadapt.recipe;

import com.aem.bulkauthoring.docadapt.content.ContentDocument;
import com.aem.bulkauthoring.docadapt.content.ContentUnit;
import com.aem.bulkauthoring.docadapt.content.DocTexts;
import com.aem.bulkauthoring.docadapt.model.DocBlock;
import com.aem.bulkauthoring.docadapt.model.FormattedText;
import com.aem.bulkauthoring.docadapt.model.NormalizedDocument;
import com.aem.bulkauthoring.docadapt.model.ParagraphBlock;
import com.aem.bulkauthoring.docadapt.model.TableBlock;
import com.aem.bulkauthoring.docadapt.model.TableCell;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * USB publishing documents organised as "Component N: ..." sections, each followed by an
 * Element/Content table. Currently reads:
 * <ul>
 *   <li>page title and URL name: the "Page title" row of the "Meta-descriptions" table (text
 *       before the first {@code |}); falls back to the first text paragraph below the logo;</li>
 *   <li>Component 1: the {@code H1} and {@code Image} rows;</li>
 *   <li>Component 2 (Key Finding): the {@code Unordered list} row, one bullet per paragraph.</li>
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
                fields.put("headlineHtml", ContentUnit.heading(1, h1.joinedFormatted()).toHtml());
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
                for (FormattedText p : list.getFormattedParagraphs()) {
                    FormattedText trimmed = p.trim();
                    if (trimmed.isBlank()) {
                        continue;
                    }
                    n++;
                    fields.put("bullet:" + n, ContentUnit.paragraph(trimmed).toHtml());
                }
            }
        }

        String pageName = DocTexts.pageNameFromTitle(title);
        return new ContentDocument(ID, title, new ArrayList<>(), pageName, "", fields);
    }

    /**
     * Raw "Page title" value from the "Meta-descriptions and AEM information" table
     * (header {@code Info type | Content}); empty when absent.
     */
    private static String findPageTitle(List<DocBlock> blocks) {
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
            TableCell cell = cellFor(table, PAGE_TITLE_ELEMENT);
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
