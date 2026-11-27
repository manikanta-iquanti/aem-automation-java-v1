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
                Map.of(base, FieldFormat.PLAIN));

        JsonNode lists = new ObjectMapper().readTree(out)
                .path("jcr:content").path("root").path("synopsis").path("bulletedLists");
        assertEquals("one", lists.path("item0").path("bulletedList").asText());
        assertEquals("two", lists.path("item1").path("bulletedList").asText());
        assertEquals("three", lists.path("item2").path("bulletedList").asText());
        assertEquals("four", lists.path("item3").path("bulletedList").asText());
        assertFalse(lists.has("item1_2"));
        assertTrue(lists.has("item3"));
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
