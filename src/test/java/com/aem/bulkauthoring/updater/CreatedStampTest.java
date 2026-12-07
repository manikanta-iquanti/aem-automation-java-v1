package com.aem.bulkauthoring.updater;

import com.aem.bulkauthoring.docadapt.content.ReadingTime;
import com.aem.bulkauthoring.packagebuilder.DocViewXmlWriter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreatedStampTest {

    private static final String BLUEPRINT = "{\"jcr:primaryType\":\"cq:Page\","
            + "\"jcr:created\":\"Wed Dec 02 2026 12:19:15 GMT+0530\","
            + "\"jcr:content\":{\"jcr:primaryType\":\"cq:PageContent\","
            + "\"jcr:created\":\"Wed Dec 02 2026 12:19:15 GMT+0530\",\"jcr:title\":\"T\","
            + "\"root\":{\"jcr:primaryType\":\"nt:unstructured\","
            + "\"jcr:created\":\"Tue Dec 01 2026 06:16:59 GMT-0600\"}}}";

    @Test
    void updaterStampsPageRootAndContentWithTheCurrentTime(@TempDir Path dir) throws Exception {
        File blueprint = dir.resolve("bp.json").toFile();
        Files.writeString(blueprint.toPath(), BLUEPRINT);
        File out = dir.resolve("out.json").toFile();

        new BlueprintUpdater().update(blueprint, List.of(), out, Map.of());

        JsonNode page = new ObjectMapper().readTree(out);
        for (String created : List.of(page.path("jcr:created").asText(),
                page.path("jcr:content").path("jcr:created").asText())) {
            OffsetDateTime parsed = OffsetDateTime.parse(created,
                    DateTimeFormatter.ofPattern("EEE MMM dd yyyy HH:mm:ss 'GMT'xx", Locale.ENGLISH));
            assertTrue(Duration.between(parsed, OffsetDateTime.now()).abs().getSeconds() < 30, created);
        }
        // Components keep what the blueprint had.
        assertEquals("Tue Dec 01 2026 06:16:59 GMT-0600",
                page.path("jcr:content").path("root").path("jcr:created").asText());
    }

    @Test
    void packageKeepsCreatedAsJcrDateOnlyForPageAndContent() throws Exception {
        JsonNode page = new ObjectMapper().readTree(BLUEPRINT);
        StringWriter xml = new StringWriter();
        new DocViewXmlWriter().write(page, xml);

        String text = xml.toString();
        assertEquals(2, text.split("jcr:created=\"\\{Date\\}2026-12-02T12:19:15\\.000\\+05:30\"", -1).length - 1,
                text);
        assertFalse(text.contains("2026-12-01"), text);
    }

    @Test
    void readingTimeLabels() {
        assertEquals("1 min read", ReadingTime.label(""));
        assertEquals("1 min read", ReadingTime.label("<p>" + "word ".repeat(200) + "</p>"));
        assertEquals("9 mins read", ReadingTime.label("<p>" + "word ".repeat(1800) + "</p>"));
        assertEquals(3, ReadingTime.wordCount("<p>One <b>two</b> three&nbsp;</p>"));
    }
}
