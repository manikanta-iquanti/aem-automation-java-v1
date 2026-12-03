package com.aem.bulkauthoring.docadapt.bind;

import com.aem.bulkauthoring.docadapt.catalog.SlotCatalog;
import com.aem.bulkauthoring.docadapt.catalog.SlotGroup;
import com.aem.bulkauthoring.docadapt.content.ContentDocument;
import com.aem.bulkauthoring.docadapt.content.ContentUnit;
import com.aem.bulkauthoring.docadapt.content.DocTexts;
import com.aem.bulkauthoring.docadapt.mapping.SlotBinding;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Binds a canonical ContentDocument onto discovered template slots. */
public final class BindingEngine {

    public static final String SECTION_SEPARATOR = "#";
    /**
     * Directive marker {@code <component path>#exclude} with value {@code true}: the package
     * builder removes that component from the page.
     */
    public static final String EXCLUDE_SUFFIX = SECTION_SEPARATOR + "exclude";
    static final String FIELD_PREFIX = "field:";
    /** Group 1: owning synopsis component path; group 2: zero-based item index. */
    private static final Pattern BULLET_ITEM =
            Pattern.compile("^(.*)/bulletedLists/item(\\d+)/bulletedList$");
    /** Group 1: 1-based accordion row, as in {@code row3-1}. */
    private static final Pattern ACCORDION_ROW_TEXT =
            Pattern.compile("/row\\d+-(\\d+)/[^/]+/text$");
    /** Group 1: zero-based {@code defaultAccordionList/itemN}. */
    private static final Pattern ACCORDION_TITLE =
            Pattern.compile("/defaultAccordionList/item(\\d+)/ltpHeadingText$");
    private static final String ARTICLE_TEXT_PROPERTY = "text";
    /** Page properties such as {@code /jcr:content/cq:canonicalUrl} sit directly under this node. */
    private static final String PAGE_CONTENT_PATH = "/jcr:content";
    /** Field prefix for the HTML of internal-links column N (1-based). */
    public static final String INTERNAL_LINKS_COLUMN = "internalLinksCol:";
    /** Field with the styled content block {@code count} value for the used columns. */
    public static final String INTERNAL_LINKS_COUNT = "internalLinksCount";
    /** Group 1: styled content block path; group 2: zero-based {@code contentBlocks/itemN}. */
    private static final Pattern LINK_COLUMN_BODY = Pattern.compile(
            "(?i)^(.*styledcontentblock[^/]*)/contentBlocks/item(\\d+)/bodytext$");
    private static final Pattern LINK_COLUMN_COUNT =
            Pattern.compile("(?i)^(.*styledcontentblock[^/]*)/count$");

    public BoundSlots bind(ContentDocument content,
                           SlotCatalog catalog,
                           List<SlotBinding> overrides) {
        if (overrides != null && !overrides.isEmpty()) {
            return applyOverrides(content, catalog, overrides);
        }
        if (content.hasFields()) {
            return bindFields(content, catalog);
        }
        SlotGroup sectionTarget = firstRichGroup(catalog);
        if (content.sections().size() > 1 && sectionTarget != null) {
            return sections(content, catalog, sectionTarget);
        }
        if (catalog.isDumpShape()) {
            return dump(content, catalog);
        }
        return sequential(content, catalog);
    }

    /** Marker path for 1-based section {@code n}: base path for 1, {@code path#n} after. */
    public static String sectionPath(String basePath, int n) {
        return n <= 1 ? basePath : basePath + SECTION_SEPARATOR + n;
    }

    private BoundSlots sections(ContentDocument content, SlotCatalog catalog, SlotGroup target) {
        Map<String, String> values = emptyValues(catalog);
        Map<String, String> units = new LinkedHashMap<>();
        List<SlotBinding> bindings = new ArrayList<>();

        for (SlotGroup g : catalog.getGroups()) {
            if (g.getRole() == SlotGroup.Role.PAGE_TITLE && g.getContentPath() != null) {
                put(values, units, bindings, g.getContentPath(), "title", content.getTitle());
            }
        }

        List<String> sections = content.sections();
        String base = target.getContentPath();
        for (int i = 0; i < sections.size(); i++) {
            int n = i + 1;
            put(values, units, bindings, sectionPath(base, n), "section:" + n, sections.get(i));
        }
        fillSatellites(target, null, values);
        fillMetaDescription(content, catalog, values, units, bindings);
        return new BoundSlots(values, units, bindings, "sections");
    }

    /**
     * Binds recipe-supplied named fields by marker property name. Used by recipes whose target
     * markers are not generic title/body slots (for example the BB USB article blueprint).
     * Markers without a rule stay empty.
     */
    private BoundSlots bindFields(ContentDocument content, SlotCatalog catalog) {
        Map<String, String> values = emptyValues(catalog);
        Map<String, String> units = new LinkedHashMap<>();
        List<SlotBinding> bindings = new ArrayList<>();

        Set<String> headlineParents = new HashSet<>();
        for (String path : catalog.getPaths()) {
            if ("headlinetext".equalsIgnoreCase(DocTexts.lastSegment(path))) {
                headlineParents.add(DocTexts.parentPath(path));
            }
        }

        List<String> paths = catalog.getPaths();
        String articleText = articleTextPath(catalog);
        int articleIndex = articleText == null ? -1 : paths.indexOf(articleText);

        // Synopsis components after the article text module are the final takeaways.
        Set<String> takeawayComponents = new HashSet<>();
        if (articleIndex >= 0) {
            for (int i = articleIndex + 1; i < paths.size(); i++) {
                Matcher m = BULLET_ITEM.matcher(String.valueOf(paths.get(i)));
                if (m.find()) {
                    takeawayComponents.add(m.group(1));
                }
            }
        }

        for (int i = 0; i < paths.size(); i++) {
            String path = paths.get(i);
            if (path == null || path.equals(articleText)) {
                continue;
            }
            String prop = DocTexts.lastSegment(path);
            if ("jcr:title".equalsIgnoreCase(prop)) {
                put(values, units, bindings, path, "title", content.getTitle());
            } else if (PAGE_CONTENT_PATH.equals(DocTexts.parentPath(path))
                    && "cq:canonicalUrl".equalsIgnoreCase(prop)) {
                put(values, units, bindings, path, FIELD_PREFIX + "canonicalUrl",
                        content.field("canonicalUrl"));
            } else if (PAGE_CONTENT_PATH.equals(DocTexts.parentPath(path))
                    && "blogReadTime".equalsIgnoreCase(prop)) {
                put(values, units, bindings, path, FIELD_PREFIX + "blogReadTime",
                        content.field("blogReadTime"));
            } else if ("headlinetext".equalsIgnoreCase(prop)) {
                put(values, units, bindings, path, FIELD_PREFIX + "headlineHtml",
                        content.field("headlineHtml"));
            } else if ("imagePath".equalsIgnoreCase(prop)
                    && headlineParents.contains(DocTexts.parentPath(path))) {
                put(values, units, bindings, path, FIELD_PREFIX + "imagePath",
                        content.field("imagePath"));
            } else if ("heading".equalsIgnoreCase(prop)
                    && takeawayComponents.contains(DocTexts.parentPath(path))) {
                put(values, units, bindings, path, FIELD_PREFIX + "takeawaysHeadingHtml",
                        content.field("takeawaysHeadingHtml"));
            } else if (bindAccordion(content, path, values, units, bindings)) {
                // accordion row body or item title
            } else {
                Matcher m = BULLET_ITEM.matcher(path);
                if (m.find()) {
                    int item = Integer.parseInt(m.group(2)) + 1;
                    boolean takeaway = articleIndex >= 0 && i > articleIndex;
                    String key = (takeaway ? "takeaway:" : "bullet:") + item;
                    put(values, units, bindings, path, FIELD_PREFIX + key, content.field(key));
                }
            }
        }

        bindExtraItems(content, paths, articleIndex, values, units, bindings);
        excludeAccordionsWithoutFaqs(content, paths, values);
        bindInternalLinks(content, paths, values, units, bindings);
        if (articleText != null) {
            bindArticleSections(content, catalog, articleText, values, units, bindings);
        }
        fillMetaDescription(content, catalog, values, units, bindings);
        return new BoundSlots(values, units, bindings, "usb-fields");
    }

    /**
     * The source can have more list items than the template has item markers. The extras are
     * bound as {@code <last item marker>#2}, {@code #3}, ...; the filler repeats the marker and
     * the package builder clones the last item node, so the list grows to the document's size.
     */
    private static void bindExtraItems(ContentDocument content,
                                       List<String> paths,
                                       int articleIndex,
                                       Map<String, String> values,
                                       Map<String, String> units,
                                       List<SlotBinding> bindings) {
        Map<String, String> lastItemPath = new LinkedHashMap<>();
        Map<String, Integer> lastItemIndex = new LinkedHashMap<>();
        Map<String, Boolean> takeaway = new HashMap<>();
        for (int i = 0; i < paths.size(); i++) {
            Matcher m = BULLET_ITEM.matcher(String.valueOf(paths.get(i)));
            if (!m.find()) {
                continue;
            }
            String component = m.group(1);
            int index = Integer.parseInt(m.group(2));
            if (index >= lastItemIndex.getOrDefault(component, -1)) {
                lastItemIndex.put(component, index);
                lastItemPath.put(component, paths.get(i));
            }
            takeaway.put(component, articleIndex >= 0 && i > articleIndex);
        }
        for (Map.Entry<String, String> entry : lastItemPath.entrySet()) {
            String prefix = takeaway.get(entry.getKey()) ? "takeaway:" : "bullet:";
            int templateItems = lastItemIndex.get(entry.getKey()) + 1;
            for (int item = templateItems + 1; !content.field(prefix + item).isBlank(); item++) {
                put(values, units, bindings,
                        sectionPath(entry.getValue(), item - templateItems + 1),
                        FIELD_PREFIX + prefix + item,
                        content.field(prefix + item));
            }
        }
        bindExtraAccordionItems(content, paths, ACCORDION_ROW_TEXT, 0, "faqBody:",
                values, units, bindings);
        bindExtraAccordionItems(content, paths, ACCORDION_TITLE, 1, "faqTitle:",
                values, units, bindings);
    }

    /**
     * Internal links go to the styled content block's {@code contentBlocks/itemN/bodytext}, one
     * column per item (the recipe has already split them over at most three columns). Template
     * items beyond the used columns are removed, a template with fewer items grows by cloning
     * the last one, and a source without the section drops the whole block.
     */
    private static void bindInternalLinks(ContentDocument content,
                                          List<String> paths,
                                          Map<String, String> values,
                                          Map<String, String> units,
                                          List<SlotBinding> bindings) {
        int columns = 0;
        while (!content.field(INTERNAL_LINKS_COLUMN + (columns + 1)).isBlank()) {
            columns++;
        }
        Map<String, String> lastPath = new LinkedHashMap<>();
        Map<String, Integer> lastIndex = new HashMap<>();
        for (String path : paths) {
            String p = String.valueOf(path);
            Matcher body = LINK_COLUMN_BODY.matcher(p);
            if (body.matches()) {
                String component = body.group(1);
                int index = Integer.parseInt(body.group(2));
                if (columns == 0) {
                    values.put(component + EXCLUDE_SUFFIX, "true");
                } else if (index < columns) {
                    String key = INTERNAL_LINKS_COLUMN + (index + 1);
                    put(values, units, bindings, path, FIELD_PREFIX + key, content.field(key));
                    if (index >= lastIndex.getOrDefault(component, -1)) {
                        lastIndex.put(component, index);
                        lastPath.put(component, path);
                    }
                } else {
                    values.put(p.substring(0, p.lastIndexOf('/')) + EXCLUDE_SUFFIX, "true");
                }
                continue;
            }
            Matcher count = LINK_COLUMN_COUNT.matcher(p);
            if (count.matches()) {
                if (columns == 0) {
                    values.put(count.group(1) + EXCLUDE_SUFFIX, "true");
                } else {
                    put(values, units, bindings, path, FIELD_PREFIX + INTERNAL_LINKS_COUNT,
                            content.field(INTERNAL_LINKS_COUNT));
                }
            }
        }
        for (Map.Entry<String, String> entry : lastPath.entrySet()) {
            int templateColumns = lastIndex.get(entry.getKey()) + 1;
            for (int n = templateColumns + 1; n <= columns; n++) {
                String key = INTERNAL_LINKS_COLUMN + n;
                put(values, units, bindings,
                        sectionPath(entry.getValue(), n - templateColumns + 1),
                        FIELD_PREFIX + key, content.field(key));
            }
        }
    }

    /** A source without an FAQs section drops the accordion component from the page. */
    private static void excludeAccordionsWithoutFaqs(ContentDocument content,
                                                     List<String> paths,
                                                     Map<String, String> values) {
        for (String key : content.getFields().keySet()) {
            if (key.startsWith("faqTitle:") || key.startsWith("faqBody:")) {
                return;
            }
        }
        for (String path : paths) {
            for (Pattern marker : List.of(ACCORDION_ROW_TEXT, ACCORDION_TITLE)) {
                Matcher m = marker.matcher(String.valueOf(path));
                if (m.find()) {
                    values.put(path.substring(0, m.start()) + EXCLUDE_SUFFIX, "true");
                }
            }
        }
    }

    /**
     * Same growth for FAQs: when the template keeps only the first accordion row / title item,
     * FAQ 2..N continue as {@code <last marker>#2}, {@code #3}, ... The package builder clones
     * the {@code rowX-N} wrapper and the {@code itemN} node, so both stay in step.
     *
     * @param indexOffset added to the number captured from the marker to get the FAQ count
     *                    ({@code rowX-N} is 1-based, {@code itemN} is 0-based)
     */
    private static void bindExtraAccordionItems(ContentDocument content,
                                                List<String> paths,
                                                Pattern marker,
                                                int indexOffset,
                                                String keyPrefix,
                                                Map<String, String> values,
                                                Map<String, String> units,
                                                List<SlotBinding> bindings) {
        Map<String, String> lastPath = new LinkedHashMap<>();
        Map<String, Integer> lastCount = new HashMap<>();
        for (String path : paths) {
            Matcher m = marker.matcher(String.valueOf(path));
            if (!m.find()) {
                continue;
            }
            String component = path.substring(0, m.start());
            int count = Integer.parseInt(m.group(1)) + indexOffset;
            if (count >= lastCount.getOrDefault(component, 0)) {
                lastCount.put(component, count);
                lastPath.put(component, path);
            }
        }
        for (Map.Entry<String, String> entry : lastPath.entrySet()) {
            int templateCount = lastCount.get(entry.getKey());
            // Rows and titles must stay in step, so an FAQ missing one of them still gets its slot.
            int faqCount = 0;
            for (String key : content.getFields().keySet()) {
                if (key.startsWith("faqTitle:") || key.startsWith("faqBody:")) {
                    faqCount = Math.max(faqCount,
                            Integer.parseInt(key.substring(key.indexOf(':') + 1)));
                }
            }
            for (int n = templateCount + 1; n <= faqCount; n++) {
                put(values, units, bindings,
                        sectionPath(entry.getValue(), n - templateCount + 1),
                        FIELD_PREFIX + keyPrefix + n,
                        content.field(keyPrefix + n));
            }
        }
    }

    /**
     * The template's article text module: the first {@code .../text} rich-text marker that is not
     * in a right-rail column. Its sections are bound as {@code path}, {@code path#2}, ...
     */
    private static String articleTextPath(SlotCatalog catalog) {
        for (String path : catalog.getPaths()) {
            if (path == null || !ARTICLE_TEXT_PROPERTY.equalsIgnoreCase(DocTexts.lastSegment(path))) {
                continue;
            }
            if (path.toLowerCase(Locale.ROOT).contains("/rightpar")) {
                continue;
            }
            if (ACCORDION_ROW_TEXT.matcher(path).find()) {
                continue;
            }
            SlotGroup g = catalog.groupForPath(path);
            if (g != null && g.getRole() == SlotGroup.Role.RICH_TEXT
                    && path.equals(g.getContentPath())) {
                return path;
            }
        }
        return null;
    }

    /** FAQ answer {@code N} goes to {@code row3-N}; FAQ title {@code N} goes to {@code item(N-1)}. */
    private static boolean bindAccordion(ContentDocument content,
                                         String path,
                                         Map<String, String> values,
                                         Map<String, String> units,
                                         List<SlotBinding> bindings) {
        Matcher row = ACCORDION_ROW_TEXT.matcher(path);
        if (row.find()) {
            String key = "faqBody:" + Integer.parseInt(row.group(1));
            put(values, units, bindings, path, FIELD_PREFIX + key, content.field(key));
            return true;
        }
        Matcher title = ACCORDION_TITLE.matcher(path);
        if (title.find()) {
            String key = "faqTitle:" + (Integer.parseInt(title.group(1)) + 1);
            put(values, units, bindings, path, FIELD_PREFIX + key, content.field(key));
            return true;
        }
        return false;
    }

    private static void bindArticleSections(ContentDocument content,
                                            SlotCatalog catalog,
                                            String base,
                                            Map<String, String> values,
                                            Map<String, String> units,
                                            List<SlotBinding> bindings) {
        List<String> sections = content.sections();
        for (int i = 0; i < sections.size(); i++) {
            int n = i + 1;
            put(values, units, bindings, sectionPath(base, n), "section:" + n, sections.get(i));
        }
        SlotGroup g = catalog.groupForPath(base);
        if (g != null) {
            fillSatellites(g, null, values);
        }
    }

    private static SlotGroup firstRichGroup(SlotCatalog catalog) {
        for (SlotGroup g : catalog.getGroups()) {
            if ((g.getRole() == SlotGroup.Role.RICH_TEXT || g.getRole() == SlotGroup.Role.CALLOUT)
                    && g.getContentPath() != null) {
                return g;
            }
        }
        return null;
    }

    private BoundSlots dump(ContentDocument content, SlotCatalog catalog) {
        Map<String, String> values = emptyValues(catalog);
        Map<String, String> units = new LinkedHashMap<>();
        List<SlotBinding> bindings = new ArrayList<>();

        for (SlotGroup g : catalog.getGroups()) {
            if (g.getRole() == SlotGroup.Role.PAGE_TITLE && g.getContentPath() != null) {
                put(values, units, bindings, g.getContentPath(), "title", content.getTitle());
                fillSatellites(g, null, values);
            } else if ((g.getRole() == SlotGroup.Role.RICH_TEXT
                    || g.getRole() == SlotGroup.Role.CALLOUT)
                    && g.getContentPath() != null) {
                put(values, units, bindings, g.getContentPath(), "blocksHtml", content.blocksHtml());
                fillSatellites(g, null, values);
            }
        }
        fillMetaDescription(content, catalog, values, units, bindings);
        return new BoundSlots(values, units, bindings, "dump");
    }

    private BoundSlots sequential(ContentDocument content, SlotCatalog catalog) {
        Map<String, String> values = emptyValues(catalog);
        Map<String, String> units = new LinkedHashMap<>();
        List<SlotBinding> bindings = new ArrayList<>();

        Deque<SlotGroup> headings = new ArrayDeque<>();
        Deque<SlotGroup> rich = new ArrayDeque<>();
        Deque<SlotGroup> lists = new ArrayDeque<>();
        SlotGroup lastRich = null;

        for (SlotGroup g : catalog.getGroups()) {
            if (g.getRole() == SlotGroup.Role.PAGE_TITLE && g.getContentPath() != null) {
                put(values, units, bindings, g.getContentPath(), "title", content.getTitle());
            } else if (g.getRole() == SlotGroup.Role.HEADING) {
                headings.add(g);
            } else if (g.getRole() == SlotGroup.Role.RICH_TEXT
                    || g.getRole() == SlotGroup.Role.CALLOUT) {
                rich.add(g);
            } else if (g.getRole() == SlotGroup.Role.LIST) {
                lists.add(g);
            }
        }

        List<ContentUnit> blocks = content.getBlocks();
        for (int i = 0; i < blocks.size(); i++) {
            ContentUnit block = blocks.get(i);
            String unitId = "block:" + i;
            switch (block.getRole()) {
                case HEADING:
                    SlotGroup head = headings.pollFirst();
                    if (head != null) {
                        fillHeading(head, block, unitId, values, units, bindings);
                    } else {
                        lastRich = appendToRich(lastRich, rich, block.toHtml(), unitId,
                                values, units, bindings);
                    }
                    break;
                case LIST:
                    SlotGroup listGroup = lists.pollFirst();
                    if (listGroup != null) {
                        String listTypePath = listGroup.getSatellitePaths().get("listType");
                        if (listTypePath != null) {
                            put(values, units, bindings, listTypePath, unitId,
                                    block.isOrdered() ? "ol" : "ul");
                        }
                        if (listGroup.getContentPath() != null) {
                            put(values, units, bindings, listGroup.getContentPath(), unitId,
                                    block.toHtml());
                            lastRich = listGroup;
                        } else {
                            lastRich = takeRich(rich, lastRich, block.toHtml(), unitId,
                                    values, units, bindings);
                        }
                    } else {
                        lastRich = takeRich(rich, lastRich, block.toHtml(), unitId,
                                values, units, bindings);
                    }
                    break;
                case PARAGRAPH:
                default:
                    lastRich = takeRich(rich, lastRich, block.toHtml(), unitId,
                            values, units, bindings);
                    break;
            }
        }
        fillMetaDescription(content, catalog, values, units, bindings);
        return new BoundSlots(values, units, bindings, "sequential");
    }

    private BoundSlots applyOverrides(ContentDocument content,
                                      SlotCatalog catalog,
                                      List<SlotBinding> overrides) {
        Map<String, String> values = emptyValues(catalog);
        Map<String, String> units = new LinkedHashMap<>();
        List<SlotBinding> bindings = new ArrayList<>();
        for (SlotBinding b : overrides) {
            if (b == null || b.getPath() == null || b.getPath().isBlank()) {
                continue;
            }
            if (b.getUnit() == null || b.getUnit().isBlank() || "__empty__".equals(b.getUnit())) {
                bindings.add(new SlotBinding(b.getUnit(), b.getPath()));
                continue;
            }
            String value = valueFor(content, b.getUnit(), b.getPath());
            put(values, units, bindings, b.getPath(), b.getUnit(), value);
            SlotGroup g = catalog.groupForPath(b.getPath());
            if (g != null) {
                fillSatellites(g, content.blockAt(blockIndex(b.getUnit())), values);
            }
        }
        return new BoundSlots(values, units, bindings, "manual");
    }

    private static Map<String, String> emptyValues(SlotCatalog catalog) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String path : catalog.getPaths()) {
            values.put(path, "");
        }
        return values;
    }

    private static void fillHeading(SlotGroup g,
                                    ContentUnit block,
                                    String unitId,
                                    Map<String, String> values,
                                    Map<String, String> units,
                                    List<SlotBinding> bindings) {
        if (g.getContentPath() != null) {
            put(values, units, bindings, g.getContentPath(), unitId, block.getText());
        }
        fillSatellites(g, block, values);
    }

    private static void fillMetaDescription(ContentDocument content,
                                            SlotCatalog catalog,
                                            Map<String, String> values,
                                            Map<String, String> units,
                                            List<SlotBinding> bindings) {
        String meta = content.getMetaDescription() == null ? "" : content.getMetaDescription();
        if (meta.isBlank()) {
            return;
        }
        for (String path : catalog.getPaths()) {
            if (path != null && "jcr:description".equalsIgnoreCase(DocTexts.lastSegment(path))) {
                put(values, units, bindings, path, "metaDescription", meta);
            }
        }
    }

    private static void fillSatellites(SlotGroup g, ContentUnit block, Map<String, String> values) {
        for (Map.Entry<String, String> e : g.getSatellitePaths().entrySet()) {
            String prop = e.getKey().toLowerCase(Locale.ROOT);
            String path = e.getValue();
            if ("textisrich".equals(prop)) {
                values.put(path, "true");
            } else if ("level".equals(prop) && block != null && block.getRole() == ContentUnit.Role.HEADING) {
                values.put(path, String.valueOf(block.getLevel()));
            } else if ("anchorid".equals(prop) && block != null) {
                values.put(path, DocTexts.slug(block.getText()));
            } else if ("listtype".equals(prop) && block != null && block.getRole() == ContentUnit.Role.LIST) {
                values.put(path, block.isOrdered() ? "ol" : "ul");
            }
        }
    }

    private static SlotGroup takeRich(Deque<SlotGroup> rich,
                                      SlotGroup lastRich,
                                      String html,
                                      String unitId,
                                      Map<String, String> values,
                                      Map<String, String> units,
                                      List<SlotBinding> bindings) {
        SlotGroup g = rich.pollFirst();
        if (g != null && g.getContentPath() != null) {
            put(values, units, bindings, g.getContentPath(), unitId, html);
            fillSatellites(g, null, values);
            return g;
        }
        return appendToRich(lastRich, rich, html, unitId, values, units, bindings);
    }

    private static SlotGroup appendToRich(SlotGroup lastRich,
                                          Deque<SlotGroup> rich,
                                          String html,
                                          String unitId,
                                          Map<String, String> values,
                                          Map<String, String> units,
                                          List<SlotBinding> bindings) {
        SlotGroup target = lastRich;
        if (target == null || target.getContentPath() == null) {
            target = rich.pollFirst();
        }
        if (target == null || target.getContentPath() == null) {
            return lastRich;
        }
        put(values, units, bindings, target.getContentPath(), unitId, html);
        fillSatellites(target, null, values);
        return target;
    }

    private static void put(Map<String, String> values,
                            Map<String, String> units,
                            List<SlotBinding> bindings,
                            String path,
                            String unitId,
                            String value) {
        if (path == null) {
            return;
        }
        String existing = values.get(path);
        if (existing != null && !existing.isBlank() && value != null && !value.isBlank()) {
            values.put(path, existing + "\n" + value);
        } else {
            values.put(path, value == null ? "" : value);
        }
        units.put(path, unitId);
        bindings.add(new SlotBinding(unitId, path));
    }

    static String valueFor(ContentDocument content, String unitId, String path) {
        if (unitId == null) {
            return "";
        }
        if ("title".equals(unitId)) {
            return content.getTitle();
        }
        if ("blocksHtml".equals(unitId)) {
            return content.blocksHtml();
        }
        if (unitId.startsWith("section:")) {
            try {
                return content.sectionHtml(Integer.parseInt(unitId.substring("section:".length())));
            } catch (NumberFormatException e) {
                return "";
            }
        }
        if (unitId.startsWith(FIELD_PREFIX)) {
            return content.field(unitId.substring(FIELD_PREFIX.length()));
        }
        ContentUnit block = content.blockAt(blockIndex(unitId));
        if (block == null) {
            return "";
        }
        String prop = DocTexts.lastSegment(path).toLowerCase(Locale.ROOT);
        if ("listtype".equals(prop)) {
            return block.isOrdered() ? "ol" : "ul";
        }
        if ("level".equals(prop)) {
            return block.getRole() == ContentUnit.Role.HEADING
                    ? String.valueOf(block.getLevel()) : "";
        }
        if ("anchorid".equals(prop)) {
            return DocTexts.slug(block.getText());
        }
        if ("jcr:title".equals(prop) || (block.getRole() == ContentUnit.Role.HEADING
                && ("text".equals(prop)))) {
            return block.getText();
        }
        return block.toHtml();
    }

    private static int blockIndex(String unitId) {
        if (unitId == null || !unitId.startsWith("block:")) {
            return -1;
        }
        try {
            return Integer.parseInt(unitId.substring("block:".length()));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
