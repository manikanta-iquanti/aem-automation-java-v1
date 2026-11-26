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
        assertTrue(!c.getFields().containsKey("bullet:4"));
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
        assertTrue(!c.getFields().containsKey("bullet:4"));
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
}
