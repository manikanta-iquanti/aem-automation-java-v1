package com.aem.bulkauthoring.service;

import com.aem.bulkauthoring.model.document.DocumentBlock;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BulkAuthoringServiceTest {

    @Test
    void pageNameComesFromSeoTitleBeforePipeNotFileName() {
        DocumentBlock title = new DocumentBlock();
        title.setId("/jcr:content/jcr:title");
        title.setValue("How Does a Business Line of Credit Work? | U.S Bank");

        String pageName = BulkAuthoringService.uniquePageName(
                "BB15_Business line of credit v4.FINAL.docx",
                List.of(title),
                new HashSet<>());

        assertEquals("how-does-a-business-line-of-credit-work", pageName);
    }

    @Test
    void pageNameFallsBackToFileNameWhenTitleIsMissing() {
        String pageName = BulkAuthoringService.uniquePageName(
                "Keep This Name.docx",
                List.of(),
                new HashSet<>());

        assertEquals("keep-this-name", pageName);
    }

    @Test
    void duplicateSeoTitlesGetNumericSuffix() {
        DocumentBlock title = new DocumentBlock();
        title.setId("/jcr:content/jcr:title");
        title.setValue("Shared Title | U.S. Bank");
        HashSet<String> used = new HashSet<>();

        assertEquals("shared-title",
                BulkAuthoringService.uniquePageName("alpha.docx", List.of(title), used));
        assertEquals("shared-title-2",
                BulkAuthoringService.uniquePageName("beta.docx", List.of(title), used));
    }
}
