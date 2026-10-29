package com.aem.bulkauthoring.docadapt.bind;

import com.aem.bulkauthoring.docadapt.catalog.SlotCatalog;
import com.aem.bulkauthoring.docadapt.content.ContentDocument;
import com.aem.bulkauthoring.docadapt.content.ContentUnit;
import com.aem.bulkauthoring.docadapt.mapping.SlotBinding;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BindingEngineTest {

    @Test
    void dumpPutsTitleAndAllBlocksHtmlIntoSingleRichText() {
        ContentDocument content = new ContentDocument(
                "usb-table-form",
                "Page title",
                List.of(
                        ContentUnit.paragraph("Hello"),
                        ContentUnit.heading(2, "Next"),
                        ContentUnit.list(false, List.of("A", "B"))
                ));
        SlotCatalog catalog = SlotCatalog.fromPaths(List.of(
                "/jcr:content/jcr:title",
                "/jcr:content/root/container/text/text",
                "/jcr:content/root/container/text/textIsRich"
        ));

        BoundSlots bound = new BindingEngine().bind(content, catalog, List.of());

        assertEquals("Page title", bound.getPathToValue().get("/jcr:content/jcr:title"));
        String html = bound.getPathToValue().get("/jcr:content/root/container/text/text");
        assertTrue(html.contains("<p>Hello</p>"));
        assertTrue(html.contains("<h2>Next</h2>"));
        assertTrue(html.contains("<li>A</li>"));
        assertEquals("true", bound.getPathToValue().get("/jcr:content/root/container/text/textIsRich"));
        assertEquals("dump", bound.getBindStrategy());
    }

    @Test
    void sequentialFillsHeadingParagraphAndListInOrder() {
        ContentDocument content = new ContentDocument(
                "word-outline",
                "Article title",
                List.of(
                        ContentUnit.paragraph("Lead paragraph"),
                        ContentUnit.heading(2, "Section"),
                        ContentUnit.list(true, List.of("One", "Two")),
                        ContentUnit.paragraph("Tail")
                ));
        SlotCatalog catalog = SlotCatalog.fromPaths(List.of(
                "/jcr:content/jcr:title",
                "/jcr:content/root/container/par/body",
                "/jcr:content/root/container/head/text",
                "/jcr:content/root/container/head/level",
                "/jcr:content/root/container/head/anchorId",
                "/jcr:content/root/container/lst/listType",
                "/jcr:content/root/container/par2/body"
        ));

        BoundSlots bound = new BindingEngine().bind(content, catalog, List.of());
        Map<String, String> v = bound.getPathToValue();

        assertEquals("sequential", bound.getBindStrategy());
        assertEquals("Article title", v.get("/jcr:content/jcr:title"));
        assertEquals("<p>Lead paragraph</p>", v.get("/jcr:content/root/container/par/body"));
        assertEquals("Section", v.get("/jcr:content/root/container/head/text"));
        assertEquals("2", v.get("/jcr:content/root/container/head/level"));
        assertEquals("section", v.get("/jcr:content/root/container/head/anchorId"));
        assertEquals("ol", v.get("/jcr:content/root/container/lst/listType"));
        assertTrue(v.get("/jcr:content/root/container/par2/body").contains("<li>One</li>"));
        assertTrue(v.get("/jcr:content/root/container/par2/body").contains("<p>Tail</p>"));
    }

    @Test
    void explicitBindingsWinOverAuto() {
        ContentDocument content = new ContentDocument(
                "word-outline",
                "T",
                List.of(ContentUnit.paragraph("Only body")));
        SlotCatalog catalog = SlotCatalog.fromPaths(List.of(
                "/jcr:content/jcr:title",
                "/jcr:content/root/a/text"
        ));
        List<SlotBinding> overrides = List.of(
                bind("title", "/jcr:content/root/a/text"),
                bind("blocksHtml", "/jcr:content/jcr:title")
        );

        BoundSlots bound = new BindingEngine().bind(content, catalog, overrides);
        assertEquals("T", bound.getPathToValue().get("/jcr:content/root/a/text"));
        assertTrue(bound.getPathToValue().get("/jcr:content/jcr:title").contains("Only body"));
        assertEquals("manual", bound.getBindStrategy());
    }

    @Test
    void sectionsBindToBasePathThenRepeatedMarkers() {
        String article = "/jcr:content/root/responsivegrid/advancedlayout_copy/leftPar/textmodule_copy/text";
        ContentDocument content = new ContentDocument(
                "usb-table-form",
                "USB title",
                List.of(
                        ContentUnit.paragraph("Intro").inSection(1),
                        ContentUnit.heading(2, "Two").inSection(2),
                        ContentUnit.paragraph("Body two").inSection(2),
                        ContentUnit.list(false, List.of("A")).inSection(3)
                ));
        SlotCatalog catalog = SlotCatalog.fromPaths(List.of(
                "/jcr:content/jcr:title",
                article
        ));

        BoundSlots bound = new BindingEngine().bind(content, catalog, List.of());
        Map<String, String> v = bound.getPathToValue();

        assertEquals("sections", bound.getBindStrategy());
        assertEquals("USB title", v.get("/jcr:content/jcr:title"));
        assertEquals("<p>Intro</p>", v.get(article));
        assertEquals("<h2>Two</h2>\n<p>Body two</p>", v.get(article + "#2"));
        assertTrue(v.get(article + "#3").contains("<li>A</li>"));
        assertEquals("section:3", bound.getPathToUnit().get(article + "#3"));
    }

    @Test
    void singleSectionStillDumps() {
        ContentDocument content = new ContentDocument(
                "usb-table-form",
                "T",
                List.of(ContentUnit.paragraph("Only").inSection(1)));
        SlotCatalog catalog = SlotCatalog.fromPaths(List.of(
                "/jcr:content/jcr:title",
                "/jcr:content/root/text/text"
        ));
        BoundSlots bound = new BindingEngine().bind(content, catalog, List.of());
        assertEquals("dump", bound.getBindStrategy());
        assertEquals("<p>Only</p>", bound.getPathToValue().get("/jcr:content/root/text/text"));
    }

    @Test
    void metaDescriptionFillsJcrDescriptionBesideH1Title() {
        ContentDocument content = new ContentDocument(
                "usb-table-form",
                "H1 title",
                List.of(ContentUnit.paragraph("Hello")),
                "how-does-a-business-line-of-credit-work",
                "A business line of credit can ease cash flow pressures.");
        SlotCatalog catalog = SlotCatalog.fromPaths(List.of(
                "/jcr:content/jcr:title",
                "/jcr:content/jcr:description",
                "/jcr:content/root/container/text/text"
        ));

        BoundSlots bound = new BindingEngine().bind(content, catalog, List.of());
        Map<String, String> values = bound.getPathToValue();

        assertEquals("H1 title", values.get("/jcr:content/jcr:title"));
        assertEquals(
                "A business line of credit can ease cash flow pressures.",
                values.get("/jcr:content/jcr:description"));
    }

    @Test
    void metaDescriptionFillsOnSectionAndSequentialBinds() {
        String article = "/jcr:content/root/text/text";
        ContentDocument sections = new ContentDocument(
                "usb-table-form",
                "H1 title",
                List.of(
                        ContentUnit.paragraph("Intro").inSection(1),
                        ContentUnit.paragraph("More").inSection(2)
                ),
                "slug",
                "Section meta");
        SlotCatalog sectionCatalog = SlotCatalog.fromPaths(List.of(
                "/jcr:content/jcr:title",
                "/jcr:content/jcr:description",
                article
        ));
        BoundSlots sectionBound = new BindingEngine().bind(sections, sectionCatalog, List.of());
        assertEquals("sections", sectionBound.getBindStrategy());
        assertEquals("H1 title", sectionBound.getPathToValue().get("/jcr:content/jcr:title"));
        assertEquals("Section meta", sectionBound.getPathToValue().get("/jcr:content/jcr:description"));

        ContentDocument sequential = new ContentDocument(
                "word-outline",
                "H1 title",
                List.of(ContentUnit.paragraph("Lead"), ContentUnit.heading(2, "Next")),
                "",
                "Sequential meta");
        SlotCatalog sequentialCatalog = SlotCatalog.fromPaths(List.of(
                "/jcr:content/jcr:title",
                "/jcr:content/jcr:description",
                "/jcr:content/root/container/par/body",
                "/jcr:content/root/container/head/text",
                "/jcr:content/root/container/head/level"
        ));
        BoundSlots sequentialBound = new BindingEngine().bind(sequential, sequentialCatalog, List.of());
        assertEquals("sequential", sequentialBound.getBindStrategy());
        assertEquals("H1 title", sequentialBound.getPathToValue().get("/jcr:content/jcr:title"));
        assertEquals(
                "Sequential meta",
                sequentialBound.getPathToValue().get("/jcr:content/jcr:description"));
    }

    private static SlotBinding bind(String unit, String path) {
        SlotBinding b = new SlotBinding();
        b.setUnit(unit);
        b.setPath(path);
        return b;
    }
}
