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
