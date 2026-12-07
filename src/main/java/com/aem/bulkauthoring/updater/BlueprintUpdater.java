package com.aem.bulkauthoring.updater;

import com.aem.bulkauthoring.blueprint.FieldFormat;
import com.aem.bulkauthoring.model.document.DocumentBlock;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Applies document blocks onto a JSON blueprint using path markers and
 * {@link FieldFormat} from the blueprint profile.
 */
public class BlueprintUpdater {

    private static final String SECTION_SEPARATOR = "#";
    /** {@code <component path>#exclude} with value true removes that component. */
    private static final String EXCLUDE_SUFFIX = SECTION_SEPARATOR + "exclude";
    private static final java.util.regex.Pattern ITEM_NAME =
            java.util.regex.Pattern.compile("^item(\\d+)$");
    /** Accordion row wrapper, for example {@code row3-2}: group 1 is {@code row3}, group 2 is 2. */
    private static final java.util.regex.Pattern ROW_NAME =
            java.util.regex.Pattern.compile("^(row\\d+)-(\\d+)$");

    private static final List<String> INSTANCE_PROPERTIES = List.of(
            "jcr:uuid",
            "jcr:created",
            "jcr:createdBy",
            "jcr:lastModified",
            "jcr:lastModifiedBy",
            "cq:lastModified",
            "cq:lastModifiedBy");

    private final ObjectMapper mapper = new ObjectMapper();

    public void update(File originalBlueprint,
                       List<DocumentBlock> blocks,
                       File outputFile,
                       Map<String, FieldFormat> formats) {
        update(originalBlueprint, blocks, outputFile, formats, List.of());
    }

    public void update(File originalBlueprint,
                       List<DocumentBlock> blocks,
                       File outputFile,
                       Map<String, FieldFormat> formats,
                       List<String> excludedPaths) {

        try {

            JsonNode root = mapper.readTree(originalBlueprint);
            ObjectNode copy = (ObjectNode) root.deepCopy();

            Map<String, String> valuesByPath = indexBlocks(blocks);
            Map<String, FieldFormat> formatMap =
                    formats == null ? Collections.emptyMap() : formats;

            // Excluded components go first so cloned rows/items continue from what remains.
            if (excludedPaths != null) {
                for (String excluded : excludedPaths) {
                    removePath(copy, excluded);
                }
            }
            removeDirectedExclusions(copy, valuesByPath);
            pruneUnselectedItems(copy, formatMap.keySet());

            Map<String, List<String>> sectionCopies = new HashMap<>();
            for (Map.Entry<String, String> entry : valuesByPath.entrySet()) {
                String path = entry.getKey();
                int section = sectionNumber(path);
                if (section > 1) {
                    String basePath = path.substring(0, path.lastIndexOf(SECTION_SEPARATOR));
                    FieldFormat format = formatMap.getOrDefault(basePath, FieldFormat.PLAIN);
                    String target = sectionTarget(copy, basePath, section, sectionCopies);
                    if (target != null) {
                        applyPath(copy, target, entry.getValue(), format);
                    }
                    continue;
                }
                FieldFormat format = formatMap.getOrDefault(path, FieldFormat.PLAIN);
                applyPath(copy, path, entry.getValue(), format);
            }

            stampCreated(copy);

            if (outputFile.getParentFile() != null) {
                outputFile.getParentFile().mkdirs();
            }

            mapper.writerWithDefaultPrettyPrinter()
                    .writeValue(outputFile, copy);

        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /** New pages are created now: page root and jcr:content get the current time. */
    private static void stampCreated(ObjectNode page) {
        String now = JcrDates.jsonNow();
        if (page.has("jcr:created")) {
            page.put("jcr:created", now);
        }
        JsonNode content = page.get("jcr:content");
        if (content != null && content.isObject() && content.has("jcr:created")) {
            ((ObjectNode) content).put("jcr:created", now);
        }
    }

    private Map<String, String> indexBlocks(List<DocumentBlock> blocks) {
        Map<String, String> values = new LinkedHashMap<>();
        for (DocumentBlock block : blocks) {
            if (block.getId() == null) {
                continue;
            }
            values.put(normalizePath(block.getId()),
                    block.getValue() == null ? "" : block.getValue());
        }
        return values;
    }

    private String normalizePath(String path) {
        String normalized = path.trim();
        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        if (normalized.endsWith("/") && normalized.length() > 1) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private void applyPath(ObjectNode root,
                           String path,
                           String value,
                           FieldFormat format) {

        String[] segments = path.startsWith("/")
                ? path.substring(1).split("/")
                : path.split("/");

        if (segments.length == 0) {
            return;
        }

        ObjectNode current = root;
        for (int i = 0; i < segments.length - 1; i++) {
            String segment = segments[i];
            JsonNode child = current.get(segment);
            if (child == null || !child.isObject()) {
                return;
            }
            current = (ObjectNode) child;
        }

        String last = segments[segments.length - 1];

        if (format == FieldFormat.LIST) {
            ObjectNode listNode;
            if (current.has(last) && current.get(last).isObject()) {
                listNode = (ObjectNode) current.get(last);
            } else {
                listNode = current.putObject(last);
                listNode.put("jcr:primaryType", "nt:unstructured");
            }
            updateListItems(listNode, value);
        } else {
            current.put(last, transformValue(format, value));
        }
    }

    /** 1-based section from a {@code path#n} marker; 1 when there is no numeric suffix. */
    static int sectionNumber(String path) {
        int hash = path.lastIndexOf(SECTION_SEPARATOR);
        if (hash <= 0 || hash == path.length() - 1) {
            return 1;
        }
        try {
            return Integer.parseInt(path.substring(hash + 1));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /**
     * Property path inside the clone of the base path's component for section {@code n}.
     * Clones are inserted as siblings directly after the previous section's component.
     * When the component sits in a {@code rowX-N} wrapper (accordion rows), the wrapper is
     * the unit that is cloned, so the copy is {@code rowX-(N+1)} with the same inner component.
     */
    private String sectionTarget(ObjectNode root,
                                 String basePath,
                                 int section,
                                 Map<String, List<String>> sectionCopies) {
        String[] segments = basePath.substring(1).split("/");
        if (segments.length < 3) {
            return null;
        }
        int unit = segments.length - 2;
        if (segments.length >= 4 && ROW_NAME.matcher(segments[segments.length - 3]).matches()) {
            unit = segments.length - 3;
        }
        ObjectNode container = root;
        for (int i = 0; i < unit; i++) {
            JsonNode child = container.get(segments[i]);
            if (child == null || !child.isObject()) {
                return null;
            }
            container = (ObjectNode) child;
        }
        String baseName = segments[unit];
        String property = String.join("/",
                java.util.Arrays.copyOfRange(segments, unit + 1, segments.length));
        JsonNode base = container.get(baseName);
        if (base == null || !base.isObject()) {
            return null;
        }

        String parentPath = "/" + String.join("/", java.util.Arrays.copyOfRange(segments, 0, unit));
        String componentPath = parentPath + "/" + baseName;
        List<String> names = sectionCopies.computeIfAbsent(componentPath, k -> {
            List<String> list = new ArrayList<>();
            list.add(baseName);
            return list;
        });
        while (names.size() < section) {
            int n = names.size() + 1;
            String name;
            if (ITEM_NAME.matcher(baseName).matches()) {
                name = nextItemName(container);
            } else if (ROW_NAME.matcher(baseName).matches()) {
                name = nextRowName(container, baseName);
            } else {
                name = freeName(container, baseName + "_" + n);
            }
            ObjectNode clone = ((ObjectNode) base).deepCopy();
            stripInstanceProperties(clone);
            insertAfter(container, names.get(names.size() - 1), name, clone);
            names.add(name);
        }
        return parentPath + "/" + names.get(section - 1) + "/" + property;
    }

    /** Applies {@code <component>#exclude} directives and takes them out of the value map. */
    private void removeDirectedExclusions(ObjectNode root, Map<String, String> valuesByPath) {
        Iterator<Map.Entry<String, String>> it = valuesByPath.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, String> entry = it.next();
            if (!entry.getKey().endsWith(EXCLUDE_SUFFIX)) {
                continue;
            }
            if ("true".equalsIgnoreCase(entry.getValue().trim())) {
                removePath(root, entry.getKey().substring(
                        0, entry.getKey().length() - EXCLUDE_SUFFIX.length()));
            }
            it.remove();
        }
    }

    /**
     * When only some items of a multifield (itemN) have selected fields, the unselected items
     * are template samples that the page should not keep. Lists with nothing selected are left
     * as they are.
     */
    private static void pruneUnselectedItems(ObjectNode root, Iterable<String> selectedPaths) {
        Map<String, java.util.Set<String>> keep = new LinkedHashMap<>();
        for (String path : selectedPaths) {
            String[] seg = path.startsWith("/") ? path.substring(1).split("/") : path.split("/");
            if (seg.length >= 3 && ITEM_NAME.matcher(seg[seg.length - 2]).matches()) {
                String parent = String.join("/",
                        java.util.Arrays.copyOfRange(seg, 0, seg.length - 2));
                keep.computeIfAbsent(parent, k -> new java.util.HashSet<>()).add(seg[seg.length - 2]);
            }
        }
        for (Map.Entry<String, java.util.Set<String>> entry : keep.entrySet()) {
            JsonNode node = root;
            for (String segment : entry.getKey().split("/")) {
                node = node == null ? null : node.get(segment);
            }
            if (!(node instanceof ObjectNode)) {
                continue;
            }
            List<String> drop = new ArrayList<>();
            node.fieldNames().forEachRemaining(name -> {
                if (ITEM_NAME.matcher(name).matches() && !entry.getValue().contains(name)) {
                    drop.add(name);
                }
            });
            ((ObjectNode) node).remove(drop);
        }
    }

    /** Accordion rows are named rowX-1, rowX-2, ...; a cloned row continues that sequence. */
    private static String nextRowName(ObjectNode container, String baseName) {
        java.util.regex.Matcher base = ROW_NAME.matcher(baseName);
        base.matches();
        String prefix = base.group(1);
        int max = 0;
        Iterator<String> names = container.fieldNames();
        while (names.hasNext()) {
            java.util.regex.Matcher m = ROW_NAME.matcher(names.next());
            if (m.matches() && m.group(1).equals(prefix)) {
                max = Math.max(max, Integer.parseInt(m.group(2)));
            }
        }
        return prefix + "-" + (max + 1);
    }

    /** Multifield items are named item0, item1, ...; a cloned item continues that sequence. */
    private static String nextItemName(ObjectNode container) {
        int max = -1;
        Iterator<String> names = container.fieldNames();
        while (names.hasNext()) {
            java.util.regex.Matcher m = ITEM_NAME.matcher(names.next());
            if (m.matches()) {
                max = Math.max(max, Integer.parseInt(m.group(1)));
            }
        }
        return "item" + (max + 1);
    }

    private static String freeName(ObjectNode container, String candidate) {
        if (!container.has(candidate)) {
            return candidate;
        }
        int i = 1;
        while (container.has(candidate + "_" + i)) {
            i++;
        }
        return candidate + "_" + i;
    }

    private static void insertAfter(ObjectNode container, String afterKey, String key, JsonNode value) {
        Map<String, JsonNode> ordered = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = container.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            ordered.put(field.getKey(), field.getValue());
            if (field.getKey().equals(afterKey)) {
                ordered.put(key, value);
            }
        }
        if (!ordered.containsKey(key)) {
            ordered.put(key, value);
        }
        container.removeAll();
        container.setAll(ordered);
    }

    private static void stripInstanceProperties(ObjectNode node) {
        node.remove(INSTANCE_PROPERTIES);
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            JsonNode child = fields.next().getValue();
            if (child.isObject()) {
                stripInstanceProperties((ObjectNode) child);
            }
        }
    }

    private void removePath(ObjectNode root, String path) {
        if (root == null || path == null || path.isBlank()) {
            return;
        }
        String normalized = normalizePath(path);
        String[] segments = normalized.substring(1).split("/");
        if (segments.length == 0 || segments[0].isEmpty()) {
            return;
        }
        ObjectNode current = root;
        for (int i = 0; i < segments.length - 1; i++) {
            JsonNode child = current.get(segments[i]);
            if (child == null || !child.isObject()) {
                return;
            }
            current = (ObjectNode) child;
        }
        current.remove(segments[segments.length - 1]);
    }

    private String transformValue(FieldFormat format, String value) {
        if (value == null) {
            value = "";
        }
        if (format == FieldFormat.HTML) {
            return toHtml(value);
        }
        return value;
    }

    /** Visible for tests. Converts Word/plain text into RTE HTML, including bullet lists. */
    String toHtml(String value) {
        if (looksLikeHtml(value)) {
            return value;
        }

        String[] lines = value.split("\\R", -1);
        StringBuilder html = new StringBuilder();
        List<String> paragraph = new ArrayList<>();
        List<String> list = new ArrayList<>();

        for (String raw : lines) {
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) {
                flushList(html, list);
                flushParagraph(html, paragraph);
                continue;
            }
            if (trimmed.matches("^[-*]\\s+.+")) {
                flushParagraph(html, paragraph);
                list.add(trimmed.replaceFirst("^[-*]\\s+", ""));
            } else {
                flushList(html, list);
                paragraph.add(trimmed);
            }
        }
        flushList(html, list);
        flushParagraph(html, paragraph);

        if (html.length() == 0) {
            return "<p></p>";
        }
        return html.toString().trim();
    }

    private void flushParagraph(StringBuilder html, List<String> paragraph) {
        if (paragraph.isEmpty()) {
            return;
        }
        String joined = String.join("\n", paragraph);
        html.append("<p>").append(escapeXml(joined).replace("\n", "<br/>")).append("</p>\n");
        paragraph.clear();
    }

    private void flushList(StringBuilder html, List<String> list) {
        if (list.isEmpty()) {
            return;
        }
        html.append("<ul>\n");
        for (String item : list) {
            html.append("<li>").append(escapeXml(item)).append("</li>\n");
        }
        html.append("</ul>\n");
        list.clear();
    }

    private boolean looksLikeHtml(String value) {
        String trimmed = value.trim();
        return trimmed.startsWith("<") && trimmed.contains(">");
    }

    private String escapeXml(String value) {
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private void updateListItems(ObjectNode itemsNode, String value) {
        List<String> items = parseListItems(value);
        if (items.isEmpty()) {
            return;
        }

        for (int i = 0; i < items.size(); i++) {
            String itemKey = "item" + i;
            ObjectNode itemNode;
            if (itemsNode.has(itemKey) && itemsNode.get(itemKey).isObject()) {
                itemNode = (ObjectNode) itemsNode.get(itemKey);
            } else {
                itemNode = itemsNode.putObject(itemKey);
                itemNode.put("jcr:primaryType", "nt:unstructured");
            }
            itemNode.put("text", items.get(i));
        }
    }

    private List<String> parseListItems(String value) {
        List<String> items = new ArrayList<>();
        String[] lines = value.split("\\R");

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            trimmed = trimmed.replaceFirst("^[-*]\\s+", "");
            items.add(trimmed);
        }

        if (items.size() == 1 && items.get(0).contains(" - ")) {
            String[] parts = items.get(0).split("\\s+-\\s+");
            if (parts.length > 1) {
                items.clear();
                for (String part : parts) {
                    String trimmed = part.trim().replaceFirst("^[-*]\\s+", "");
                    if (!trimmed.isEmpty()) {
                        items.add(trimmed);
                    }
                }
            }
        }

        return items;
    }
}
