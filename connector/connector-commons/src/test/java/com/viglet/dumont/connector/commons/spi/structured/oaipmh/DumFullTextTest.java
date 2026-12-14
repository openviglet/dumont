/*
 * Copyright (C) 2016-2026 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
 * even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If
 * not, see <https://www.gnu.org/licenses/>.
 */

package com.viglet.dumont.connector.commons.spi.structured.oaipmh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.PDF;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.ocr.TesseractOCRConfig;
import org.apache.tika.parser.pages.TextPolicy;
import org.apache.tika.parser.pdf.PDFParserConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import com.viglet.dumont.connector.commons.text.DumOcrSettings;
import com.viglet.dumont.connector.commons.text.DumTextExtractor;
import com.viglet.dumont.connector.commons.text.DumTextExtractor.Outcome;
import com.viglet.dumont.connector.commons.text.DumTextExtractor.Page;
import com.viglet.dumont.connector.commons.text.DumTextExtractor.PageSource;

/** D384: a repository source's OCR choice as a parse setup, and the pages it reports. */
class DumFullTextTest {

    @Test
    void noSettingsMeansOcrOffEvenWhereTesseractIsInstalled() {
        ParseContext context = new ParseContext();
        DumFullText.parseSetup(null).accept(context);

        assertTrue(context.get(TesseractOCRConfig.class).isSkipOcr());
        assertEquals(TextPolicy.EXTRACT, context.get(PDFParserConfig.class).getPages().getText());
    }

    @Test
    void settingsTurnPageByPageOcrOnInTheirLanguage() {
        ParseContext context = new ParseContext();
        DumFullText.parseSetup(new DumOcrSettings(null, "por+eng", null, null, null)).accept(context);

        assertFalse(context.get(TesseractOCRConfig.class).isSkipOcr());
        assertEquals("por+eng", context.get(TesseractOCRConfig.class).getLanguage());
        assertEquals(TextPolicy.AUTO, context.get(PDFParserConfig.class).getPages().getText());
    }

    @Test
    void ocrPagesAreReadFromThePdfParsersCount() {
        Metadata metadata = new Metadata();
        assertEquals(0, DumFullText.ocrPages(metadata));
        metadata.set(PDF.OCR_PAGE_COUNT, 4);
        assertEquals(4, DumFullText.ocrPages(metadata));
    }

    @Test
    void pageValuesNameTheirPageAndSkipBlankPages() {
        DumFullText text = new DumFullText("a b", 0, List.of(new Page(1, " Intro \n", PageSource.TEXT_LAYER),
                new Page(2, "  ", PageSource.NONE), new Page(3, "Ata", PageSource.OCR)));
        assertEquals(List.of("p. 1: Intro", "p. 3: Ata"), text.pageValues());
        assertTrue(DumFullText.of("plain").pageValues().isEmpty());
    }

    @Test
    void aDocumentWithoutPagesKeepsItsTextButNoPage() throws DumFullText.HeapExhausted {
        DumTextExtractor.PagedExtraction extraction = new DumTextExtractor.PagedExtraction(
                List.of(new Page(1, " Texto do DSpace. ", PageSource.TEXT_LAYER)), new Metadata(), Outcome.COMPLETE);

        DumFullText plain = DumFullText.from(extraction, false).orElseThrow();
        assertEquals("Texto do DSpace.", plain.text());
        assertTrue(plain.pages().isEmpty());
        assertEquals(1, DumFullText.from(extraction, true).orElseThrow().pages().size());
        assertFalse(DumFullText.from(new DumTextExtractor.PagedExtraction(List.of(), new Metadata(),
                Outcome.FAILED), true).isPresent());
    }

    @Test
    void aParseThatRanOutOfHeapIsReportedRatherThanReadAsEmpty() {
        DumTextExtractor.PagedExtraction exhausted = new DumTextExtractor.PagedExtraction(List.of(), new Metadata(),
                Outcome.OUT_OF_MEMORY);
        assertThrows(DumFullText.HeapExhausted.class, () -> DumFullText.from(exhausted, true));
    }

    @Test
    void theRunRecordNamesTheItemsThatRanOutOfHeap() {
        DumFullTextTally tally = new DumFullTextTally(true);
        tally.heapExhausted("oai:repo:1");
        assertEquals(List.of("1 item(s) ran out of memory reading their text and were indexed without it: "
                + "oai:repo:1; raise the heap or lower the OCR DPI"), tally.notes());
    }
}
