package com.aem.bulkauthoring.analyzer;

import com.aem.bulkauthoring.blueprint.FieldFormat;
import com.aem.bulkauthoring.model.Blueprint;
import com.aem.bulkauthoring.model.BlueprintComponent;
import com.aem.bulkauthoring.model.BlueprintProperty;
import com.aem.bulkauthoring.model.document.DocumentBlock;
import com.aem.bulkauthoring.updater.BlueprintUpdater;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NestedMultifieldTest {

    private static final String BLUEPRINT = "{"
            + "\"jcr:content\":{\"root\":{"
            + "\"synopsis\":{\"sling:resourceType\":\"site/synopsis\",\"heading\":\"Overview\","
            + "\"bulletedLists\":{\"jcr:primaryType\":\"nt:unstructured\","
            + "\"item0\":{\"jcr:primaryType\":\"nt:unstructured\",\"bulletedList\":\"A\"},"
            + "\"item1\":{\"jcr:primaryType\":\"nt:unstructured\",\"bulletedList\":\"B\"}},"
            + "\"cq:responsive\":{\"default\":{\"width\":\"1\"}}},"
            + "\"hero\":{\"sling:resourceType\":\"site/hero\",\"title\":\"T\","
            + "\"inner\":{\"sling:resourceType\":\"site/inner\",\"label\":\"L\"}}"
            + "}}}";

    @Test
    void exposesNestedItemValuesOnTheOwningComponent(@TempDir Path dir) throws Exception {
        Blueprint blueprint = new BlueprintAnalyzer().analyze(write(dir));

        BlueprintComponent synopsis = component(blueprint, "synopsis");
        List<String> names = synopsis.getProperties().stream()
                .map(BlueprintProperty::getName).collect(Collectors.toList());
        assertEquals(List.of("heading",
                "bulletedLists/item0/bulletedList",
                "bulletedLists/item1/bulletedList"), names);

        // A child that is its own component keeps its fields to itself.
        assertEquals(List.of("title"), component(blueprint, "hero").getProperties().stream()
                .map(BlueprintProperty::getName).collect(Collectors.toList()));
        assertEquals(List.of("label"), component(blueprint, "inner").getProperties().stream()
                .map(BlueprintProperty::getName).collect(Collectors.toList()));
    }

    @Test
    void clonedItemsContinueTheItemSequence(@TempDir Path dir) throws Exception {
        String base = "/jcr:content/root/synopsis/bulletedLists/item1/bulletedList";
        File out = dir.resolve("out.json").toFile();
        new BlueprintUpdater().update(write(dir),
                List.of(block("/jcr:content/root/synopsis/bulletedLists/item0/bulletedList", "one"),
                        block(base, "two"),
                        block(base + "#2", "three"),
                        block(base + "#3", "four")),
                out,
                Map.of(base, FieldFormat.PLAIN,
                        "/jcr:content/root/synopsis/bulletedLists/item0/bulletedList",
                        FieldFormat.PLAIN));

        JsonNode lists = new ObjectMapper().readTree(out)
                .path("jcr:content").path("root").path("synopsis").path("bulletedLists");
        assertEquals("one", lists.path("item0").path("bulletedList").asText());
        assertEquals("two", lists.path("item1").path("bulletedList").asText());
        assertEquals("three", lists.path("item2").path("bulletedList").asText());
        assertEquals("four", lists.path("item3").path("bulletedList").asText());
        assertFalse(lists.has("item1_2"));
        assertTrue(lists.has("item3"));
    }

    @Test
    void accordionGrowsFromOneTitleItemAndOneRow(@TempDir Path dir) throws Exception {
        String acc = "/jcr:content/root/acc";
        String blueprint = "{\"jcr:content\":{\"root\":{\"acc\":{\"sling:resourceType\":\"site/acc\","
                + "\"defaultAccordionList\":{"
                + "\"item0\":{\"ltpHeadingText\":\"s0\"},"
                + "\"item1\":{\"ltpHeadingText\":\"s1\"},"
                + "\"item2\":{\"ltpHeadingText\":\"s2\"}},"
                + "\"row3-1\":{\"sling:resourceType\":\"grid\",\"text\":{\"sling:resourceType\":\"site/text\",\"text\":\"b1\"}},"
                + "\"row3-2\":{\"sling:resourceType\":\"grid\",\"text_copy\":{\"sling:resourceType\":\"site/text\",\"text\":\"b2\"}},"
                + "\"row3-3\":{\"sling:resourceType\":\"grid\",\"text_copy\":{\"sling:resourceType\":\"site/text\",\"text\":\"b3\"}}"
                + "}}}}";
        Path file = dir.resolve("acc.json");
        Files.writeString(file, blueprint);
        String title = acc + "/defaultAccordionList/item0/ltpHeadingText";
        String body = acc + "/row3-1/text/text";
        File out = dir.resolve("acc-out.json").toFile();
        new BlueprintUpdater().update(file.toFile(),
                List.of(block(title, "Q1"), block(title + "#2", "Q2"), block(title + "#3", "Q3"),
                        block(body, "<p>A1</p>"), block(body + "#2", "<p>A2</p>"),
                        block(body + "#3", "<p>A3</p>")),
                out,
                Map.of(title, FieldFormat.PLAIN, body, FieldFormat.HTML),
                List.of(acc + "/row3-2", acc + "/row3-3"));

        JsonNode a = new ObjectMapper().readTree(out).path("jcr:content").path("root").path("acc");
        JsonNode items = a.path("defaultAccordionList");
        assertEquals("Q1", items.path("item0").path("ltpHeadingText").asText());
        assertEquals("Q2", items.path("item1").path("ltpHeadingText").asText());
        assertEquals("Q3", items.path("item2").path("ltpHeadingText").asText());
        assertFalse(items.has("item3"));
        assertEquals("<p>A1</p>", a.path("row3-1").path("text").path("text").asText());
        assertEquals("<p>A2</p>", a.path("row3-2").path("text").path("text").asText());
        assertEquals("<p>A3</p>", a.path("row3-3").path("text").path("text").asText());
        assertFalse(a.has("row3-4"));
    }

    @Test
    void excludeDirectiveRemovesTheComponentAndIsNotWrittenAsAValue(@TempDir Path dir) throws Exception {
        File out = dir.resolve("excl-out.json").toFile();
        new BlueprintUpdater().update(write(dir),
                List.of(block("/jcr:content/root/synopsis/heading", "ignored"),
                        block("/jcr:content/root/synopsis#exclude", "true"),
                        block("/jcr:content/root/hero/title", "Kept")),
                out, Map.of());

        JsonNode root = new ObjectMapper().readTree(out).path("jcr:content").path("root");
        assertFalse(root.has("synopsis"));
        assertFalse(root.has("synopsis#exclude"));
        assertEquals("Kept", root.path("hero").path("title").asText());
    }

    private static File write(Path dir) throws Exception {
        Path file = dir.resolve("bp.json");
        Files.writeString(file, BLUEPRINT);
        return file.toFile();
    }

    private static BlueprintComponent component(Blueprint blueprint, String name) {
        return blueprint.getComponents().stream()
                .filter(c -> name.equals(c.getName())).findFirst().orElseThrow();
    }

    private static DocumentBlock block(String id, String value) {
        DocumentBlock b = new DocumentBlock();
        b.setId(id);
        b.setValue(value);
        return b;
    }
}
