package com.aem.bulkauthoring.docadapt;

import com.aem.bulkauthoring.docadapt.extract.SourceDocumentNormalizer;
import com.aem.bulkauthoring.docadapt.mapping.SourceMappingLoader;
import com.aem.bulkauthoring.docadapt.model.NormalizedDocument;
import com.aem.bulkauthoring.docadapt.review.AdaptReviewModel;
import com.aem.bulkauthoring.docadapt.strategy.ExtractedSlot;
import com.aem.bulkauthoring.docadapt.strategy.RuleEngineStrategy;
import com.aem.bulkauthoring.docadapt.mapping.SourceMapping;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocAdaptServiceTest {

    private static final File USB_SOURCE =
            new File("input/raw-source-docs/USB new content hub page1.docx");
    private static final File TEMPLATE = new File("input/templates/normal-page.docx");

    @Test
    void usbMappingExtractsTitleAndHtmlBody() throws Exception {
        assertTrue(USB_SOURCE.isFile(), "USB sample source missing");
        assertTrue(TEMPLATE.isFile(), "normal-page template missing");

        var mapping = SourceMappingLoader.loadById("usb-content-hub-normal-page");
        NormalizedDocument doc = new SourceDocumentNormalizer().normalize(USB_SOURCE);
        List<ExtractedSlot> slots = new RuleEngineStrategy().apply(doc, mapping);

        assertEquals(2, slots.size());
        ExtractedSlot title = slots.get(0);
        assertEquals("/jcr:content/jcr:title", title.getPath());
        assertEquals(
                "Tips for Manufacturers During Economic Uncertainty | U.S Bank",
                title.getValue());

        ExtractedSlot body = slots.get(1);
        assertEquals("/jcr:content/root/container/container/text/text", body.getPath());
        assertTrue(body.getValue().contains("<p>During periods of turbulence"));
        assertTrue(body.getValue().contains("<h2>Fight uncertainty with optimization</h2>"));
        assertTrue(body.getValue().contains("<ul>"));
        assertTrue(body.getValue().contains("<li>Streamlining payment processes</li>"));
        assertFalse(body.getValue().toLowerCase().contains("disclosures"),
                "Body should stop before Disclosures");
    }

    @Test
    void adaptWritesFilledTemplateAndReview() throws Exception {
        assertTrue(USB_SOURCE.isFile());
        DocAdaptService service = new DocAdaptService();
        DocAdaptService.AdaptJobResult result =
                service.run("usb-content-hub-normal-page", List.of(USB_SOURCE));

        assertEquals(1, result.reviews.size());
        AdaptReviewModel review = result.reviews.get(0);
        assertEquals("USB new content hub page1.docx", review.getSourceFile());
        assertFalse(review.getSourcePlainText().isBlank());

        File adapted = new File("output/adapted-articles", review.getAdaptedFile());
        assertTrue(adapted.isFile());

        try (FileInputStream in = new FileInputStream(adapted);
             XWPFDocument document = new XWPFDocument(in)) {
            List<XWPFParagraph> paras = document.getParagraphs();
            String titleMarker = null;
            String titleValue = null;
            String bodyMarker = null;
            String bodyValue = null;
            String current = null;
            StringBuilder buf = new StringBuilder();
            for (XWPFParagraph p : paras) {
                String text = p.getText() == null ? "" : p.getText().trim();
                if (text.startsWith("[[") && text.endsWith("]]")) {
                    if ("/jcr:content/jcr:title".equals(current)) {
                        titleValue = buf.toString().trim();
                    } else if (current != null && current.contains("text/text")) {
                        bodyValue = buf.toString().trim();
                    }
                    current = text.substring(2, text.length() - 2);
                    buf.setLength(0);
                    if ("/jcr:content/jcr:title".equals(current)) {
                        titleMarker = text;
                    } else if (current.contains("text/text")) {
                        bodyMarker = text;
                    }
                } else if (current != null && !text.isEmpty()) {
                    if (buf.length() > 0) {
                        buf.append('\n');
                    }
                    buf.append(text);
                }
            }
            if ("/jcr:content/jcr:title".equals(current)) {
                titleValue = buf.toString().trim();
            } else if (current != null && current.contains("text/text")) {
                bodyValue = buf.toString().trim();
            }

            assertTrue(titleMarker != null && titleMarker.contains("jcr:title"));
            assertEquals(
                    "Tips for Manufacturers During Economic Uncertainty",
                    titleValue);
            assertEquals(
                    "tips-for-manufacturers-during-economic-uncertainty.docx",
                    review.getAdaptedFile());
            assertTrue(bodyMarker != null && bodyMarker.contains("text/text"));
            assertTrue(bodyValue != null && bodyValue.contains("<h2>"));
        }

        File reviewJson = new File("output/adapted-articles",
                review.getAdaptedFile().replace(".docx", ".review.json"));
        assertTrue(reviewJson.isFile());
    }

    @Test
    void adaptedFileUsesSeoSlugAndFallsBackToSourceName(@TempDir Path temp) throws Exception {
        File template = new File(temp.toFile(), "template.docx");
        writeTemplate(template);
        File plain = new File(temp.toFile(), "Keep This Name.docx");
        writeSource(plain, "Plain headline", null, null);
        File outDir = new File(temp.toFile(), "out");

        SourceMapping mapping = mapping(template, outDir);
        DocAdaptService.AdaptJobResult result =
                new DocAdaptService().run(mapping, List.of(plain));

        assertEquals(1, result.reviews.size());
        assertEquals("Keep This Name.docx", result.reviews.get(0).getSourceFile());
        assertEquals("Keep This Name.docx", result.reviews.get(0).getAdaptedFile());
        assertTrue(new File(outDir, "Keep This Name.docx").isFile());
    }

    @Test
    void duplicateSeoSlugsGetNumericSuffix(@TempDir Path temp) throws Exception {
        File template = new File(temp.toFile(), "template.docx");
        writeTemplate(template);
        File first = new File(temp.toFile(), "alpha.docx");
        File second = new File(temp.toFile(), "beta.docx");
        writeSource(first, "First H1",
                "Shared Title | U.S. Bank", "First meta description.");
        writeSource(second, "Second H1",
                "Shared Title | U.S. Bank", "Second meta description.");
        File outDir = new File(temp.toFile(), "out");

        SourceMapping mapping = mapping(template, outDir);
        DocAdaptService.AdaptJobResult result =
                new DocAdaptService().run(mapping, List.of(first, second));

        assertEquals("alpha.docx", result.reviews.get(0).getSourceFile());
        assertEquals("shared-title.docx", result.reviews.get(0).getAdaptedFile());
        assertEquals("beta.docx", result.reviews.get(1).getSourceFile());
        assertEquals("shared-title-2.docx", result.reviews.get(1).getAdaptedFile());
        assertTrue(new File(outDir, "shared-title.docx").isFile());
        assertTrue(new File(outDir, "shared-title-2.docx").isFile());
        assertEquals(
                "Second meta description.",
                markerValue(new File(outDir, "shared-title-2.docx"), "/jcr:content/jcr:description"));
        assertEquals(
                "Shared Title",
                markerValue(new File(outDir, "shared-title-2.docx"), "/jcr:content/jcr:title"));
    }

    private static SourceMapping mapping(File template, File outDir) {
        SourceMapping mapping = new SourceMapping();
        mapping.setId("seo-name-test");
        mapping.setTargetTemplate(template.getPath());
        mapping.setSourceRecipe("usb-table-form");
        mapping.setOutputDir(outDir.getPath());
        return mapping;
    }

    private static void writeTemplate(File file) throws Exception {
        try (XWPFDocument doc = new XWPFDocument()) {
            doc.createParagraph().createRun().setText("[[/jcr:content/jcr:title]]");
            doc.createParagraph().createRun().setText("seed title");
            doc.createParagraph().createRun().setText("[[/jcr:content/jcr:description]]");
            doc.createParagraph().createRun().setText("seed description");
            doc.createParagraph().createRun().setText("[[/jcr:content/root/text/text]]");
            doc.createParagraph().createRun().setText("seed body");
            try (FileOutputStream out = new FileOutputStream(file)) {
                doc.write(out);
            }
        }
    }

    private static void writeSource(File file, String h1, String pageTitle, String meta)
            throws Exception {
        try (XWPFDocument doc = new XWPFDocument()) {
            XWPFTable headline = doc.createTable(2, 2);
            headline.getRow(0).getCell(0).setText("Headline");
            headline.getRow(1).getCell(0).setText("*H1");
            headline.getRow(1).getCell(1).setText(h1);
            if (pageTitle != null || meta != null) {
                XWPFTable seo = doc.createTable(3, 2);
                seo.getRow(0).getCell(0).setText("SEO");
                seo.getRow(1).getCell(0).setText("*Meta description");
                seo.getRow(1).getCell(1).setText(meta == null ? "" : meta);
                seo.getRow(2).getCell(0).setText("*Page title (55 characters)");
                seo.getRow(2).getCell(1).setText(pageTitle == null ? "" : pageTitle);
            }
            XWPFTable body = doc.createTable(1, 1);
            body.getRow(0).getCell(0).setText("*Body");
            XWPFTable elements = doc.createTable(2, 2);
            elements.getRow(0).getCell(0).setText("Element");
            elements.getRow(0).getCell(1).setText("Content");
            elements.getRow(1).getCell(0).setText("p-text");
            elements.getRow(1).getCell(1).setText("Body copy");
            try (FileOutputStream out = new FileOutputStream(file)) {
                doc.write(out);
            }
        }
    }

    private static String markerValue(File docx, String markerPath) throws Exception {
        try (FileInputStream in = new FileInputStream(docx);
             XWPFDocument document = new XWPFDocument(in)) {
            String current = null;
            StringBuilder buf = new StringBuilder();
            String found = null;
            for (XWPFParagraph p : document.getParagraphs()) {
                String text = p.getText() == null ? "" : p.getText().trim();
                if (text.startsWith("[[") && text.endsWith("]]")) {
                    if (markerPath.equals(current)) {
                        found = buf.toString().trim();
                    }
                    current = text.substring(2, text.length() - 2);
                    buf.setLength(0);
                } else if (current != null && !text.isEmpty()) {
                    if (buf.length() > 0) {
                        buf.append('\n');
                    }
                    buf.append(text);
                }
            }
            if (markerPath.equals(current)) {
                found = buf.toString().trim();
            }
            return found;
        }
    }
}
