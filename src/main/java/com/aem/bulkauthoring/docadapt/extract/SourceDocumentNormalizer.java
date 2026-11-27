package com.aem.bulkauthoring.docadapt.extract;

import com.aem.bulkauthoring.docadapt.content.DocTexts;
import com.aem.bulkauthoring.docadapt.model.DocBlock;
import com.aem.bulkauthoring.docadapt.model.FormattedText;
import com.aem.bulkauthoring.docadapt.model.NormalizedDocument;
import com.aem.bulkauthoring.docadapt.model.ParagraphBlock;
import com.aem.bulkauthoring.docadapt.model.TableBlock;
import com.aem.bulkauthoring.docadapt.model.TableCell;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** POI → generic ordered blocks. No source-family logic. */
public final class SourceDocumentNormalizer {

    public NormalizedDocument normalize(File docx) throws IOException {
        try (FileInputStream in = new FileInputStream(docx);
             XWPFDocument document = new XWPFDocument(in)) {
            List<DocBlock> blocks = new ArrayList<>();
            for (IBodyElement element : document.getBodyElements()) {
                if (element instanceof XWPFParagraph) {
                    XWPFParagraph p = (XWPFParagraph) element;
                    FormattedText formatted = ParagraphTextReader.read(p);
                    if (formatted.isBlank()) {
                        continue;
                    }
                    String style = p.getStyle() == null ? "" : p.getStyle();
                    int headingLevel = DocTexts.headingLevelFromStyle(style);
                    boolean listItem = p.getNumID() != null;
                    boolean ordered = listItem && isOrdered(formatted.plainText());
                    blocks.add(new ParagraphBlock(
                            formatted, style, headingLevel, listItem, ordered));
                } else if (element instanceof XWPFTable) {
                    blocks.add(readTable((XWPFTable) element));
                }
            }
            return new NormalizedDocument(docx.getName(), blocks);
        }
    }

    private static boolean isOrdered(String text) {
        return text != null && text.trim().matches("^\\d+[.)]\\s+.*");
    }

    /** Word numbering of a table-cell paragraph: none, bullet, or ordered (any other format). */
    private static TableCell.ListKind cellListKind(XWPFParagraph p) {
        if (p.getNumID() == null) {
            return TableCell.ListKind.NONE;
        }
        String fmt = p.getNumFmt();
        if (fmt == null || fmt.isBlank() || "bullet".equalsIgnoreCase(fmt)
                || "none".equalsIgnoreCase(fmt)) {
            return TableCell.ListKind.BULLET;
        }
        return TableCell.ListKind.ORDERED;
    }

    private static TableBlock readTable(XWPFTable table) {
        List<List<TableCell>> rows = new ArrayList<>();
        for (XWPFTableRow row : table.getRows()) {
            List<TableCell> cells = new ArrayList<>();
            for (XWPFTableCell cell : row.getTableCells()) {
                List<FormattedText> paras = new ArrayList<>();
                List<TableCell.ListKind> kinds = new ArrayList<>();
                for (XWPFParagraph p : cell.getParagraphs()) {
                    FormattedText formatted = ParagraphTextReader.read(p);
                    if (!formatted.isBlank()) {
                        paras.add(formatted);
                        kinds.add(cellListKind(p));
                    }
                }
                cells.add(TableCell.ofFormatted(paras, kinds));
            }
            rows.add(cells);
        }
        return new TableBlock(rows);
    }
}
