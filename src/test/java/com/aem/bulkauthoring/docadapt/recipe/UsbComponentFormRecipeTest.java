package com.aem.bulkauthoring.docadapt.recipe;

import com.aem.bulkauthoring.docadapt.bind.BindingEngine;
import com.aem.bulkauthoring.docadapt.bind.BoundSlots;
import com.aem.bulkauthoring.docadapt.catalog.SlotCatalog;
import com.aem.bulkauthoring.docadapt.content.ContentDocument;
import com.aem.bulkauthoring.docadapt.extract.SourceDocumentNormalizer;
import com.aem.bulkauthoring.docadapt.model.NormalizedDocument;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UsbComponentFormRecipeTest {

    private static final File SAVINGS =
            new File("input/raw-source-docs/How to choose savings account for business_11_4 - Copy.docx");
    private static final File POS =
            new File("input/raw-source-docs/Do you have the best Point of Sale for an internet outage_10_30 - Copy.docx");
    private static final File OLD_USB =
            new File("input/raw-source-docs/USB new content hub page1.docx");

    @Test
    void extractsTitleHeadlineImageAndBulletsFromSavingsDoc() throws Exception {
        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(SAVINGS));

        assertEquals("usb-component-form", c.getRecipeId());
        assertEquals("How To Choose The Right Business Savings Account", c.getTitle());
        assertEquals("how-to-choose-the-right-business-savings-account", c.getPageName());
        assertEquals("<h1>How to choose the right business savings account</h1>",
                c.field("headlineHtml"));
        assertTrue(c.field("imagePath").startsWith("/content/dam/usbank/en/images/photos/"));
        assertTrue(c.field("bullet:1").startsWith("<p>Business savings accounts and money market"));
        assertTrue(c.getFields().containsKey("bullet:3"));
        assertFalse(c.getFields().containsKey("bullet:4"));
    }

    @Test
    void extractsPosDoc() throws Exception {
        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(POS));

        assertEquals("How to use a POS system offline in an internet outage", c.getTitle());
        assertEquals("how-to-use-a-pos-system-offline-in-an-internet-outage", c.getPageName());
        assertEquals("<h1>How to use a POS system offline in an internet outage</h1>",
                c.field("headlineHtml"));
        assertTrue(c.field("imagePath").startsWith("/content/dam/usbank/"));
        assertTrue(c.getFields().containsKey("bullet:3"));
        assertFalse(c.getFields().containsKey("bullet:4"));
    }

    @Test
    void autoDetectPicksComponentFormOnlyForComponentDocs() throws Exception {
        SourceRecipeDetector detector = new SourceRecipeDetector();
        SourceDocumentNormalizer n = new SourceDocumentNormalizer();
        assertEquals("usb-component-form", detector.resolve("auto", n.normalize(SAVINGS)).id());
        assertEquals("usb-component-form", detector.resolve("auto", n.normalize(POS)).id());
        assertEquals("usb-table-form", detector.resolve("auto", n.normalize(OLD_USB)).id());
        assertTrue(detector.recipeIds().contains("usb-component-form"));
    }

    @Test
    void savingsArticleSplitsTextModulesAtH2AndStopsAtFinalTakeaways() throws Exception {
        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(SAVINGS));

        List<String> sections = c.sections();
        assertEquals(3, sections.size());
        assertTrue(sections.get(0).startsWith("<p>Starting and growing a business"));
        assertTrue(sections.get(1).startsWith(h2("Business savings account types")));
        assertTrue(sections.get(2).startsWith(h2("Identify business savings goals")));
        assertTrue(sections.get(2).contains(h3("Compare account interest rates")));
        assertFalse(c.blocksHtml().contains("Compare the rates"));

        assertTrue(c.field("takeawaysHeadingHtml").contains("Final takeaways and next steps"));
        assertEquals(4, countPrefix(c, "takeaway:"));
        assertTrue(c.field("takeaway:1").contains("Compare the rates:"));
    }

    @Test
    void posArticleKeepsContinuationRowsAndNumberedListInSectionTwo() throws Exception {
        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(POS));

        List<String> sections = c.sections();
        assertEquals(2, sections.size());
        String second = sections.get(1);
        assertTrue(second.startsWith(h2("What your POS needs to do during an outage")));
        assertTrue(second.contains(h3("How POS systems accept payments offline")));
        assertTrue(second.contains("Track inventory even when internet is down"));
        assertTrue(second.contains(h3("How to prepare your POS system for an outage"))
                || second.contains("How to prepare your POS system for an outage"));
        assertTrue(second.contains("<ol>"));
        assertTrue(second.contains("<ul>"));
        assertFalse(c.blocksHtml().contains("Prioritize reliability"));

        assertEquals(5, countPrefix(c, "takeaway:"));
        assertTrue(c.field("takeaway:5").contains("Schedule a consultation"));
    }

    @Test
    void posFaqsPairTitleThenBodyInDocumentOrder() throws Exception {
        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(POS));

        assertEquals("Can a POS system work without internet?", c.field("faqTitle:1"));
        assertEquals("What should I do if my POS system goes down?", c.field("faqTitle:2"));
        assertFalse(c.getFields().containsKey("faqTitle:3"));
        assertTrue(c.field("faqBody:1").startsWith("<p>Yes. Many modern POS systems"));
        assertTrue(c.field("faqBody:1").contains("<p>Transactions are stored securely"));
        assertTrue(c.field("faqBody:2").startsWith("<p>First, check whether"));
    }

    @Test
    void savingsDocHasNoFaqSection() throws Exception {
        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(SAVINGS));
        assertEquals(0, countPrefix(c, "faqTitle:"));
        assertEquals(0, countPrefix(c, "faqBody:"));
    }

    @Test
    void bindsFaqsByRowNumberNotJsonOrder() throws Exception {
        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(POS));
        String acc = "/jcr:content/root/responsivegrid/accordions_copy";
        String article = "/jcr:content/root/responsivegrid/advancedlayout_copy/leftPar/textmodule_copy/text";
        SlotCatalog catalog = SlotCatalog.fromPaths(List.of(
                acc + "/row3-6/text_copy/text",
                acc + "/row3-1/text/text",
                acc + "/row3-2/text_copy/text",
                acc + "/defaultAccordionList/item0/ltpHeadingText",
                acc + "/defaultAccordionList/item1/ltpHeadingText",
                acc + "/defaultAccordionList/item2/ltpHeadingText",
                article));

        Map<String, String> v = new BindingEngine().bind(c, catalog, List.of()).getPathToValue();

        assertEquals(c.field("faqBody:1"), v.get(acc + "/row3-1/text/text"));
        assertEquals(c.field("faqBody:2"), v.get(acc + "/row3-2/text_copy/text"));
        assertEquals("", v.get(acc + "/row3-6/text_copy/text"));
        assertEquals(c.field("faqTitle:1"), v.get(acc + "/defaultAccordionList/item0/ltpHeadingText"));
        assertEquals(c.field("faqTitle:2"), v.get(acc + "/defaultAccordionList/item1/ltpHeadingText"));
        assertEquals("", v.get(acc + "/defaultAccordionList/item2/ltpHeadingText"));
        assertTrue(v.get(article).startsWith("<p>"));
    }

    @Test
    void bindsArticleSectionsAndTakeawaysToTemplateMarkers() throws Exception {
        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(SAVINGS));
        String lead = "/jcr:content/root/responsivegrid/advancedlayout_copy/leftPar";
        String rightRailText = lead + "/rightpar_copy/responsivegrid/textmodule/text";
        String text = lead + "/textmodule_copy/text";
        String takeawayComp = lead + "/articlesynopsis_1887";
        SlotCatalog catalog = SlotCatalog.fromPaths(List.of(
                rightRailText,
                text,
                takeawayComp + "/heading",
                takeawayComp + "/bulletedLists/item0/bulletedList",
                takeawayComp + "/bulletedLists/item1/bulletedList"));

        BoundSlots bound = new BindingEngine().bind(c, catalog, List.of());
        Map<String, String> v = bound.getPathToValue();

        assertTrue(v.get(text).startsWith("<p>Starting and growing a business"));
        assertTrue(v.get(text + "#2").startsWith(h2("Business savings account types")));
        assertTrue(v.get(text + "#3").startsWith(h2("Identify business savings goals")));
        assertEquals("", v.get(rightRailText));
        assertTrue(v.get(takeawayComp + "/heading").contains("Final takeaways and next steps"));
        assertTrue(v.get(takeawayComp + "/bulletedLists/item0/bulletedList")
                .contains("Compare the rates:"));
        assertTrue(v.get(takeawayComp + "/bulletedLists/item1/bulletedList")
                .contains("Know the requirements:"));
        // The template has two items; the doc's 3rd and 4th takeaways continue the last marker.
        assertEquals(c.field("takeaway:3"), v.get(takeawayComp + "/bulletedLists/item1/bulletedList#2"));
        assertEquals(c.field("takeaway:4"), v.get(takeawayComp + "/bulletedLists/item1/bulletedList#3"));
        assertFalse(v.containsKey(takeawayComp + "/bulletedLists/item1/bulletedList#4"));
    }

    @Test
    void bindsFieldsToBlueprintMarkersAndLeavesOthersEmpty() throws Exception {
        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(SAVINGS));
        String hdr = "/jcr:content/root/responsivegrid/articleheader_copy";
        String left = "/jcr:content/root/responsivegrid/advancedlayout_copy/leftPar/articlesynopsis";
        String right = "/jcr:content/root/responsivegrid/advancedlayout_copy/leftPar/rightpar_copy/articlesynopsis_copy";
        SlotCatalog catalog = SlotCatalog.fromPaths(List.of(
                "/jcr:content/jcr:title",
                hdr + "/headlinetext",
                hdr + "/imagePath",
                left + "/bulletedLists/item0/bulletedList",
                left + "/bulletedLists/item1/bulletedList",
                left + "/bulletedLists/item2/bulletedList",
                right + "/bulletedLists/item0/bulletedList",
                right + "/bulletedLists/item1/bulletedList",
                right + "/bulletedLists/item2/bulletedList",
                right + "/bulletedLists/item3/bulletedList",
                "/jcr:content/root/other/blogTitle"));

        BoundSlots bound = new BindingEngine().bind(c, catalog, List.of());
        Map<String, String> v = bound.getPathToValue();

        assertEquals(c.getTitle(), v.get("/jcr:content/jcr:title"));
        assertEquals(c.field("headlineHtml"), v.get(hdr + "/headlinetext"));
        assertEquals(c.field("imagePath"), v.get(hdr + "/imagePath"));
        assertEquals(c.field("bullet:1"), v.get(left + "/bulletedLists/item0/bulletedList"));
        assertEquals(c.field("bullet:3"), v.get(right + "/bulletedLists/item2/bulletedList"));
        assertEquals("", v.get(right + "/bulletedLists/item3/bulletedList"));
        assertEquals("", v.get("/jcr:content/root/other/blogTitle"));
    }

    @Test
    void extraFaqsContinueAfterTheSingleTemplateRowAndTitle() throws Exception {
        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(POS));
        String acc = "/jcr:content/root/responsivegrid/accordions_copy";
        SlotCatalog catalog = SlotCatalog.fromPaths(List.of(
                acc + "/defaultAccordionList/item0/ltpHeadingText",
                acc + "/row3-1/text/text"));

        Map<String, String> v = new BindingEngine().bind(c, catalog, List.of()).getPathToValue();

        String title = acc + "/defaultAccordionList/item0/ltpHeadingText";
        String body = acc + "/row3-1/text/text";
        assertEquals(c.field("faqTitle:1"), v.get(title));
        assertEquals(c.field("faqTitle:2"), v.get(title + "#2"));
        assertFalse(v.containsKey(title + "#3"));
        assertEquals(c.field("faqBody:1"), v.get(body));
        assertEquals(c.field("faqBody:2"), v.get(body + "#2"));
        assertFalse(v.containsKey(body + "#3"));
    }

    @Test
    void faqAnswersAcceptAnyRowLabelAndAccordionTextOrH3Titles(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        File docx = dir.resolve("faq.docx").toFile();
        try (org.apache.poi.xwpf.usermodel.XWPFDocument d = new org.apache.poi.xwpf.usermodel.XWPFDocument()) {
            d.createParagraph().createRun().setText("FAQs");
            org.apache.poi.xwpf.usermodel.XWPFTable t = d.createTable(1, 2);
            t.getRow(0).getCell(0).setText("Element");
            t.getRow(0).getCell(1).setText("Content");
            String[][] rows = {
                    {"H2", "Frequently asked questions"},
                    {"Accordion text", "Question one?"},
                    {"P text", "Answer one."},
                    {"Accordion text", "Question two?"},
                    {"Unordered list", "Answer two."},
                    {"", "Answer two continued."},
                    {"H3", "Question three?"},
                    {"P-text", "Answer three."}};
            for (String[] r : rows) {
                org.apache.poi.xwpf.usermodel.XWPFTableRow row = t.createRow();
                row.getCell(0).setText(r[0]);
                row.getCell(1).setText(r[1]);
            }
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(docx)) {
                d.write(out);
            }
        }

        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(docx));

        assertEquals("Question one?", c.field("faqTitle:1"));
        assertEquals("Question two?", c.field("faqTitle:2"));
        assertEquals("Question three?", c.field("faqTitle:3"));
        assertTrue(c.field("faqBody:1").contains("Answer one."));
        assertTrue(c.field("faqBody:2").contains("Answer two."));
        assertTrue(c.field("faqBody:2").contains("Answer two continued."));
        assertTrue(c.field("faqBody:3").contains("Answer three."));
        assertFalse(c.getFields().containsKey("faqTitle:4"));
    }

    @Test
    void accordionIsExcludedOnlyWhenTheDocHasNoFaqs() throws Exception {
        String acc = "/jcr:content/root/responsivegrid/accordions_copy";
        SlotCatalog catalog = SlotCatalog.fromPaths(List.of(
                acc + "/defaultAccordionList/item0/ltpHeadingText",
                acc + "/row3-1/text/text"));

        Map<String, String> none = new BindingEngine().bind(
                new UsbComponentFormRecipe().extract(new SourceDocumentNormalizer().normalize(SAVINGS)),
                catalog, List.of()).getPathToValue();
        Map<String, String> some = new BindingEngine().bind(
                new UsbComponentFormRecipe().extract(new SourceDocumentNormalizer().normalize(POS)),
                catalog, List.of()).getPathToValue();

        assertEquals("true", none.get(acc + BindingEngine.EXCLUDE_SUFFIX));
        assertFalse(some.containsKey(acc + BindingEngine.EXCLUDE_SUFFIX));
    }

    @Test
    void boldInParagraphsAndListsIsKept(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        File docx = dir.resolve("bold.docx").toFile();
        try (org.apache.poi.xwpf.usermodel.XWPFDocument d =
                     new org.apache.poi.xwpf.usermodel.XWPFDocument()) {
            d.createParagraph().createRun().setText("Component 2: Key Finding");
            org.apache.poi.xwpf.usermodel.XWPFTable bullets = d.createTable(2, 2);
            bullets.getRow(0).getCell(0).setText("Element");
            bullets.getRow(0).getCell(1).setText("Content");
            bullets.getRow(1).getCell(0).setText("Unordered list");
            org.apache.poi.xwpf.usermodel.XWPFParagraph item =
                    bullets.getRow(1).getCell(1).addParagraph();
            org.apache.poi.xwpf.usermodel.XWPFRun lead = item.createRun();
            lead.setBold(true);
            lead.setText("Fees:");
            item.createRun().setText(" none.");

            d.createParagraph().createRun().setText("Component 3: Article");
            org.apache.poi.xwpf.usermodel.XWPFTable article = d.createTable(2, 2);
            article.getRow(0).getCell(0).setText("Element");
            article.getRow(0).getCell(1).setText("Content");
            article.getRow(1).getCell(0).setText("P text");
            org.apache.poi.xwpf.usermodel.XWPFParagraph body =
                    article.getRow(1).getCell(1).getParagraphs().get(0);
            org.apache.poi.xwpf.usermodel.XWPFRun bodyLead = body.createRun();
            bodyLead.setBold(true);
            bodyLead.setText("Taking orders:");
            body.createRun().setText(" Ring up items.");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(docx)) {
                d.write(out);
            }
        }

        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(docx));
        assertEquals("<p><b>Fees:</b> none.</p>", c.field("bullet:1"));
        assertTrue(c.blocksHtml().contains("<p><b>Taking orders:</b> Ring up items.</p>"));

        ContentDocument pos = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(POS));
        assertTrue(pos.blocksHtml().contains("<b>Taking orders:</b>"), pos.blocksHtml());
    }

    @Test
    void siteLinksAreRelativeAndMetaDescriptionIsRead() throws Exception {
        for (File doc : List.of(SAVINGS, POS)) {
            ContentDocument c = new UsbComponentFormRecipe()
                    .extract(new SourceDocumentNormalizer().normalize(doc));
            assertFalse(c.getMetaDescription().isBlank(), doc.getName());
            StringBuilder all = new StringBuilder(c.blocksHtml());
            c.getFields().values().forEach(all::append);
            assertFalse(all.toString().matches("(?is).*href=\"https?://(www\\.)?usbank\\.com.*"),
                    doc.getName());
            assertTrue(all.toString().contains("href=\"/"), doc.getName());
        }
        assertEquals("/a/b.html?x=1#y", UsbComponentFormRecipe.relativeHref("https://www.usbank.com/a/b.html?x=1#y"));
        assertEquals("/", UsbComponentFormRecipe.relativeHref("http://www.usbank.com"));
        assertEquals("https://cbb.appt-scheduler.usbank.com/service",
                UsbComponentFormRecipe.relativeHref("https://cbb.appt-scheduler.usbank.com/service"));
    }

    @Test
    void internalLinksSplitIntoThreeColumnsOfRelativeLinks() throws Exception {
        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(POS));

        assertEquals("3-threeup", c.field("internalLinksCount"));
        assertFalse(c.getFields().containsKey("internalLinksCol:4"));
        for (int i = 1; i <= 3; i++) {
            String col = c.field("internalLinksCol:" + i);
            assertTrue(col.startsWith("<p><a href=\"/"), col);
            assertEquals(2, col.split("</a>", -1).length - 1, col);
            assertFalse(col.contains("<ul>") || col.contains("<li>"), col);
        }
    }

    @Test
    void internalLinkColumnsAreBoundTrimmedGrownAndExcluded() {
        String scb = "/jcr:content/root/responsivegrid/styledcontentblock";
        String full = "/jcr:content/root/responsivegrid/fullspancontentblock";
        SlotCatalog three = SlotCatalog.fromPaths(List.of(
                scb + "/count",
                scb + "/contentBlocks/item0/bodytext",
                scb + "/contentBlocks/item1/bodytext",
                scb + "/contentBlocks/item2/bodytext",
                full + "/contentBlocks/item0/bodytext"));
        SlotCatalog one = SlotCatalog.fromPaths(List.of(scb + "/contentBlocks/item0/bodytext"));

        // 4 links: 2 + 1 + 1 columns
        Map<String, String> v = new BindingEngine().bind(
                linkDoc(3, "3-threeup"), three, List.of()).getPathToValue();
        assertEquals("3-threeup", v.get(scb + "/count"));
        assertEquals("c1", v.get(scb + "/contentBlocks/item0/bodytext"));
        assertEquals("c3", v.get(scb + "/contentBlocks/item2/bodytext"));
        assertEquals("", v.get(full + "/contentBlocks/item0/bodytext"));

        // 2 columns: item2 removed, count follows
        v = new BindingEngine().bind(linkDoc(2, "2-twoup"), three, List.of()).getPathToValue();
        assertEquals("2-twoup", v.get(scb + "/count"));
        assertEquals("true", v.get(scb + "/contentBlocks/item2" + BindingEngine.EXCLUDE_SUFFIX));
        assertFalse(v.containsKey(scb + "/contentBlocks/item1" + BindingEngine.EXCLUDE_SUFFIX));

        // template with one item grows to the needed columns
        v = new BindingEngine().bind(linkDoc(3, "3-threeup"), one, List.of()).getPathToValue();
        String item0 = scb + "/contentBlocks/item0/bodytext";
        assertEquals("c1", v.get(item0));
        assertEquals("c2", v.get(item0 + "#2"));
        assertEquals("c3", v.get(item0 + "#3"));

        // no Internal Linking section: the whole block is dropped
        v = new BindingEngine().bind(linkDoc(0, ""), three, List.of()).getPathToValue();
        assertEquals("true", v.get(scb + BindingEngine.EXCLUDE_SUFFIX));
        assertFalse(v.containsKey(full + BindingEngine.EXCLUDE_SUFFIX));
    }

    @Test
    void realBlueprintGetsMetaDescriptionAndRelativeLinkColumns(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        File blueprint = new File("input/blueprint/bb-usb-2-dec.json");
        org.junit.jupiter.api.Assumptions.assumeTrue(blueprint.isFile());
        String scb = "/jcr:content/root/responsivegrid/styledcontentblock";
        String desc = "/jcr:content/jcr:description";
        List<String> paths = List.of(desc, scb + "/count",
                scb + "/contentBlocks/item0/bodytext",
                scb + "/contentBlocks/item1/bodytext",
                scb + "/contentBlocks/item2/bodytext");
        ContentDocument c = new UsbComponentFormRecipe()
                .extract(new SourceDocumentNormalizer().normalize(POS));
        Map<String, String> bound = new BindingEngine()
                .bind(c, SlotCatalog.fromPaths(paths), List.of()).getPathToValue();

        File out = dir.resolve("out.json").toFile();
        java.util.Map<String, com.aem.bulkauthoring.blueprint.FieldFormat> formats = new java.util.HashMap<>();
        List<com.aem.bulkauthoring.model.document.DocumentBlock> blocks = new java.util.ArrayList<>();
        for (String path : paths) {
            formats.put(path, path.endsWith("bodytext")
                    ? com.aem.bulkauthoring.blueprint.FieldFormat.HTML
                    : com.aem.bulkauthoring.blueprint.FieldFormat.PLAIN);
            com.aem.bulkauthoring.model.document.DocumentBlock b =
                    new com.aem.bulkauthoring.model.document.DocumentBlock();
            b.setId(path);
            b.setValue(bound.get(path));
            blocks.add(b);
        }
        String json = java.nio.file.Files.readString(blueprint.toPath()).replace("\u200b", "");
        File clean = dir.resolve("bp.json").toFile();
        java.nio.file.Files.writeString(clean.toPath(), json);
        new com.aem.bulkauthoring.updater.BlueprintUpdater().update(clean, blocks, out, formats);

        com.fasterxml.jackson.databind.JsonNode root =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(out).path("jcr:content");
        assertEquals(c.getMetaDescription(), root.path("jcr:description").asText());
        com.fasterxml.jackson.databind.JsonNode block =
                root.path("root").path("responsivegrid").path("styledcontentblock");
        assertEquals("3-threeup", block.path("count").asText());
        com.fasterxml.jackson.databind.JsonNode items = block.path("contentBlocks");
        for (int i = 0; i < 3; i++) {
            String html = items.path("item" + i).path("bodytext").asText();
            assertTrue(html.startsWith("<p><a href=\"/"), html);
            assertFalse(html.contains("usbank.com"), html);
        }
    }

    @Test
    void canonicalUrlIsRelativeAndReadTimeIsEstimatedForSampleDocs() throws Exception {
        for (File doc : List.of(SAVINGS, POS)) {
            ContentDocument c = new UsbComponentFormRecipe()
                    .extract(new SourceDocumentNormalizer().normalize(doc));
            assertTrue(c.field("canonicalUrl").startsWith("/business-banking/"), c.field("canonicalUrl"));
            assertFalse(c.field("canonicalUrl").contains("usbank.com"));
            assertTrue(c.field("blogReadTime").matches("\\d+ mins? read"), c.field("blogReadTime"));
            int minutes = Integer.parseInt(c.field("blogReadTime").split(" ")[0]);
            assertTrue(minutes >= 2 && minutes <= 30, doc.getName() + " " + minutes);
        }
    }

    @Test
    void pageLevelMarkersBindButSameNamedComponentPropertiesDoNot() {
        String page = "/jcr:content";
        String component = "/jcr:content/root/responsivegrid/box";
        SlotCatalog catalog = SlotCatalog.fromPaths(List.of(
                page + "/cq:canonicalUrl", page + "/blogReadTime",
                component + "/blogReadTime", component + "/cq:canonicalUrl"));
        Map<String, String> fields = new java.util.LinkedHashMap<>();
        fields.put("canonicalUrl", "/a/b.html");
        fields.put("blogReadTime", "4 mins read");
        ContentDocument c = new ContentDocument(
                "usb-component-form", "T", List.of(), "t", "", fields);

        Map<String, String> v = new BindingEngine().bind(c, catalog, List.of()).getPathToValue();

        assertEquals("/a/b.html", v.get(page + "/cq:canonicalUrl"));
        assertEquals("4 mins read", v.get(page + "/blogReadTime"));
        assertEquals("", v.get(component + "/blogReadTime"));
        assertEquals("", v.get(component + "/cq:canonicalUrl"));
    }

    private static ContentDocument linkDoc(int columns, String count) {
        Map<String, String> fields = new java.util.LinkedHashMap<>();
        fields.put("headlineHtml", "<h1>x</h1>");
        for (int i = 1; i <= columns; i++) {
            fields.put("internalLinksCol:" + i, "c" + i);
        }
        if (columns > 0) {
            fields.put("internalLinksCount", count);
        }
        return new ContentDocument("usb-component-form", "T", List.of(), "t", "", fields);
    }

    private static long countPrefix(ContentDocument c, String prefix) {
        return c.getFields().keySet().stream().filter(k -> k.startsWith(prefix)).count();
    }

    private static String h2(String text) {
        return "<h2><span class=\"text-color-primary\"><span class=\"heading medium\">"
                + text + "</span></span></h2>";
    }

    private static String h3(String text) {
        return "<h3><span class=\"text-color-primary\"><span class=\"heading small\">"
                + text + "</span></span></h3>";
    }
}
