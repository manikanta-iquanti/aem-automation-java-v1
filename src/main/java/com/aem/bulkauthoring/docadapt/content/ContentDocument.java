package com.aem.bulkauthoring.docadapt.content;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Canonical extracted article: title + typed blocks. */
public final class ContentDocument {

    private final String recipeId;
    private final String title;
    private final List<ContentUnit> blocks;
    private final String pageName;
    private final String metaDescription;
    private final Map<String, String> fields;

    public ContentDocument(String recipeId, String title, List<ContentUnit> blocks) {
        this(recipeId, title, blocks, "", "");
    }

    public ContentDocument(String recipeId,
                           String title,
                           List<ContentUnit> blocks,
                           String pageName,
                           String metaDescription) {
        this(recipeId, title, blocks, pageName, metaDescription, Map.of());
    }

    /**
     * @param fields named values (for example {@code headlineHtml}, {@code imagePath},
     *               {@code bullet:1}) that are bound to template markers by property name
     */
    public ContentDocument(String recipeId,
                           String title,
                           List<ContentUnit> blocks,
                           String pageName,
                           String metaDescription,
                           Map<String, String> fields) {
        this.fields = Collections.unmodifiableMap(new LinkedHashMap<>(
                fields == null ? Map.<String, String>of() : fields));
        this.recipeId = recipeId == null ? "" : recipeId;
        this.title = title == null ? "" : title;
        this.blocks = Collections.unmodifiableList(new ArrayList<>(
                blocks == null ? List.of() : blocks));
        this.pageName = pageName == null ? "" : pageName;
        this.metaDescription = metaDescription == null ? "" : metaDescription;
    }

    public String getRecipeId() {
        return recipeId;
    }

    public String getTitle() {
        return title;
    }

    /** URL slug from the SEO page title, or blank when the source has none. */
    public String getPageName() {
        return pageName;
    }

    public String getMetaDescription() {
        return metaDescription;
    }

    public List<ContentUnit> getBlocks() {
        return blocks;
    }

    /** Named values bound by template property name; empty for most recipes. */
    public Map<String, String> getFields() {
        return fields;
    }

    public boolean hasFields() {
        return !fields.isEmpty();
    }

    public String field(String key) {
        String v = fields.get(key);
        return v == null ? "" : v;
    }

    public String blocksHtml() {
        StringBuilder sb = new StringBuilder();
        for (ContentUnit block : blocks) {
            String html = block.toHtml();
            if (html.isBlank()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(html);
        }
        return sb.toString();
    }

    /** HTML per source section in document order; empty when the source has no sections. */
    public List<String> sections() {
        Map<Integer, StringBuilder> bySection = new TreeMap<>();
        for (ContentUnit block : blocks) {
            if (block.getSection() <= 0) {
                continue;
            }
            String html = block.toHtml();
            if (html.isBlank()) {
                continue;
            }
            StringBuilder sb = bySection.computeIfAbsent(block.getSection(), k -> new StringBuilder());
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(html);
        }
        List<String> out = new ArrayList<>();
        for (StringBuilder sb : bySection.values()) {
            out.add(sb.toString());
        }
        return out;
    }

    public String sectionHtml(int oneBased) {
        List<String> all = sections();
        if (oneBased < 1 || oneBased > all.size()) {
            return "";
        }
        return all.get(oneBased - 1);
    }

    public List<SelectableUnit> selectableUnits() {
        List<SelectableUnit> out = new ArrayList<>();
        out.add(new SelectableUnit("title", "Title: " + DocTexts.truncate(title, 60), title));
        out.add(new SelectableUnit(
                "blocksHtml",
                "All body (HTML)",
                blocksHtml()));
        List<String> sections = sections();
        for (int i = 0; i < sections.size(); i++) {
            out.add(new SelectableUnit(
                    "section:" + (i + 1),
                    "Section " + (i + 1) + " (HTML)",
                    sections.get(i)));
        }
        for (Map.Entry<String, String> e : fields.entrySet()) {
            out.add(new SelectableUnit(
                    "field:" + e.getKey(),
                    "Field " + e.getKey() + ": " + DocTexts.truncate(e.getValue(), 50),
                    e.getValue()));
        }
        for (int i = 0; i < blocks.size(); i++) {
            ContentUnit block = blocks.get(i);
            out.add(new SelectableUnit("block:" + i, block.label(), block.toHtml()));
        }
        return out;
    }

    public ContentUnit blockAt(int index) {
        if (index < 0 || index >= blocks.size()) {
            return null;
        }
        return blocks.get(index);
    }
}
