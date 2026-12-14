/*
 *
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

package com.viglet.dumont.connector.commons.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.mime.MediaType;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.xml.sax.ContentHandler;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.PDF;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.AttributesImpl;

import com.viglet.dumont.connector.commons.text.DumTextExtractor.Outcome;
import com.viglet.dumont.connector.commons.text.DumTextExtractor.Page;
import com.viglet.dumont.connector.commons.text.DumTextExtractor.PageSource;

/** Tika extraction with a byte and a character cap (roadmap D315). */
class DumTextExtractorTest {

    private static final String SENTENCE = "Harvested full text from a repository PDF";

    @Test
    void extractsAPdf() throws IOException {
        DumTextExtractor.Extraction extraction = DumTextExtractor.withDefaults()
                .extract(new ByteArrayInputStream(pdf(SENTENCE)));

        assertEquals(Outcome.COMPLETE, extraction.outcome());
        assertTrue(extraction.text().contains(SENTENCE), extraction.text());
        assertTrue(extraction.hasText());
    }

    @Test
    void cutsTextAtTheCharacterCap() {
        String text = "abcdefghij".repeat(100);

        DumTextExtractor.Extraction extraction = DumTextExtractor.builder().maxChars(25).build()
                .extract(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));

        assertEquals(Outcome.TRUNCATED, extraction.outcome());
        assertEquals(25, extraction.text().length());
        assertTrue(extraction.hasText(), "what was read before the cap is kept");
    }

    @Test
    void refusesAStreamOverTheByteCap() throws IOException {
        byte[] pdf = pdf(SENTENCE);

        DumTextExtractor.Extraction extraction = DumTextExtractor.builder().maxBytes(pdf.length / 2).build()
                .extract(new ByteArrayInputStream(pdf));

        assertEquals(Outcome.TOO_LARGE, extraction.outcome());
        assertFalse(extraction.hasText());
    }

    @Test
    void refusesAFileOverTheByteCapWithoutReadingIt(@TempDir Path dir) throws IOException {
        Path file = Files.write(dir.resolve("big.pdf"), pdf(SENTENCE));

        assertEquals(Outcome.TOO_LARGE, DumTextExtractor.builder().maxBytes(10).build().extract(file).outcome());
        assertTrue(DumTextExtractor.withDefaults().extract(file).text().contains(SENTENCE));
    }

    @Test
    void anUnreadableDocumentFailsQuietly() {
        DumTextExtractor.Extraction extraction = DumTextExtractor.withDefaults()
                .extract(new ByteArrayInputStream("%PDF-1.7 not really".getBytes(StandardCharsets.US_ASCII)));

        assertEquals(Outcome.FAILED, extraction.outcome());
        assertEquals("", extraction.text());
    }

    @Test
    void aParseThatRunsOutOfHeapIsThatDocumentsFailureNotTheCallers() {
        Parser exhausting = new Parser() {
            @Override
            public Set<MediaType> getSupportedTypes(ParseContext context) {
                return Set.of(MediaType.TEXT_PLAIN);
            }

            @Override
            public void parse(TikaInputStream stream, ContentHandler handler, Metadata metadata,
                    ParseContext context) {
                throw new OutOfMemoryError("Java heap space");
            }
        };
        DumTextExtractor extractor = DumTextExtractor.builder().parser(() -> exhausting).build();
        byte[] text = SENTENCE.getBytes(StandardCharsets.UTF_8);

        DumTextExtractor.Extraction plain = extractor.extract(new ByteArrayInputStream(text));
        assertEquals(Outcome.OUT_OF_MEMORY, plain.outcome());
        assertEquals("", plain.text());
        DumTextExtractor.PagedExtraction paged = extractor.extractPages(new ByteArrayInputStream(text));
        assertEquals(Outcome.OUT_OF_MEMORY, paged.outcome());
        assertFalse(paged.hasText());
    }

    @Test
    void extractsAPdfPageByPage() throws IOException {
        DumTextExtractor.PagedExtraction extraction = DumTextExtractor.withDefaults()
                .extractPages(new ByteArrayInputStream(pdf("First page text", null, "Third page text")));

        assertEquals(Outcome.COMPLETE, extraction.outcome());
        assertEquals(3, extraction.pages().size(), extraction.pages().toString());
        assertEquals(1, extraction.pages().get(0).number());
        assertTrue(extraction.pages().get(0).text().contains("First page text"));
        assertEquals(PageSource.TEXT_LAYER, extraction.pages().get(0).source());
        assertEquals(PageSource.NONE, extraction.pages().get(1).source(), "a page with no text layer says so");
        assertTrue(extraction.pages().get(1).text().isBlank());
        assertTrue(extraction.pages().get(2).text().contains("Third page text"));
        assertFalse(extraction.pages().get(2).text().contains("First page text"));
        assertTrue(extraction.hasText());
    }

    @Test
    void pageTextReadsAsTheWholeExtraction() throws IOException {
        byte[] pdf = pdf("Alpha on one", "Beta on two");

        DumTextExtractor.PagedExtraction paged = DumTextExtractor.withDefaults()
                .extractPages(new ByteArrayInputStream(pdf));
        String whole = DumTextExtractor.withDefaults().extract(new ByteArrayInputStream(pdf)).text();

        assertEquals(whole.strip(), paged.text().strip());
    }

    @Test
    void aFormatWithNoPagesIsOnePage() {
        DumTextExtractor.PagedExtraction extraction = DumTextExtractor.withDefaults()
                .extractPages(new ByteArrayInputStream("plain words".getBytes(StandardCharsets.UTF_8)));

        assertEquals(Outcome.COMPLETE, extraction.outcome());
        assertEquals(1, extraction.pages().size());
        assertEquals(1, extraction.pages().get(0).number());
        assertTrue(extraction.pages().get(0).text().contains("plain words"));
        assertEquals(PageSource.TEXT_LAYER, extraction.pages().get(0).source());
    }

    @Test
    void theCharacterCapCountsAcrossPages() throws IOException {
        DumTextExtractor.PagedExtraction extraction = DumTextExtractor.builder().maxChars(20).build()
                .extractPages(new ByteArrayInputStream(pdf("0123456789abcdefghij", "never reached")));

        assertEquals(Outcome.TRUNCATED, extraction.outcome());
        assertTrue(extraction.text().length() <= 20, extraction.text());
        assertFalse(extraction.text().contains("never reached"));
        assertTrue(extraction.hasText());
    }

    @Test
    void pagesKeepTheByteCapAndFailures(@TempDir Path dir) throws IOException {
        Path file = Files.write(dir.resolve("big.pdf"), pdf(SENTENCE));

        DumTextExtractor.PagedExtraction tooLarge = DumTextExtractor.builder().maxBytes(10).build().extractPages(file);
        DumTextExtractor.PagedExtraction failed = DumTextExtractor.withDefaults()
                .extractPages(new ByteArrayInputStream("%PDF-1.7 not really".getBytes(StandardCharsets.US_ASCII)));

        assertEquals(Outcome.TOO_LARGE, tooLarge.outcome());
        assertTrue(tooLarge.pages().isEmpty());
        assertEquals(Outcome.FAILED, failed.outcome());
        assertTrue(failed.pages().isEmpty());
        assertFalse(failed.hasText());
        assertTrue(DumTextExtractor.withDefaults().extractPages(file).text().contains(SENTENCE));
    }

    @Test
    void aPageHoldingMoreThanItsTextLayerWasOcrd() throws SAXException {
        // Tika 4 writes OCR text into the page with no marker; what tells it apart is the
        // text-layer character count it records per page.
        DumTextExtractor.PageHandler handler = new DumTextExtractor.PageHandler(1000);
        handler.startElement("", "body", "body", new AttributesImpl());
        page(handler, "printed words");
        page(handler, "scanned words");
        page(handler, "both and scanned");
        page(handler, null);
        handler.endElement("", "body", "body");
        Metadata metadata = new Metadata();
        for (String chars : new String[] {"12", "0", "4", "0"}) {
            metadata.add(PDF.CHARACTERS_PER_PAGE, chars);
        }

        List<Page> pages = handler.pages(metadata);

        assertEquals(4, pages.size());
        assertEquals(PageSource.TEXT_LAYER, pages.get(0).source());
        assertEquals(PageSource.OCR, pages.get(1).source(), "no text layer, yet text: Tika OCR'd it");
        assertEquals("scanned words", pages.get(1).text());
        assertEquals(PageSource.OCR, pages.get(2).source(), "a short text layer Tika added OCR to");
        assertEquals(PageSource.NONE, pages.get(3).source());
    }

    @Test
    void withNoTextLayerCountsEveryPageWithTextIsTextLayer() throws SAXException {
        DumTextExtractor.PageHandler handler = new DumTextExtractor.PageHandler(1000);
        handler.startElement("", "body", "body", new AttributesImpl());
        page(handler, "a paragraph of a document");
        handler.endElement("", "body", "body");

        assertEquals(PageSource.TEXT_LAYER, handler.pages(new Metadata()).get(0).source());
    }

    @Test
    void capsMustBePositive() {
        assertThrows(IllegalArgumentException.class, () -> DumTextExtractor.builder().maxBytes(0));
        assertThrows(IllegalArgumentException.class, () -> DumTextExtractor.builder().maxChars(0));
    }

    /** One page as Tika's PDF parser writes it; a {@code null} text is a page with nothing on it. */
    private static void page(DumTextExtractor.PageHandler handler, String text) throws SAXException {
        AttributesImpl pageClass = new AttributesImpl();
        pageClass.addAttribute("", "class", "class", "CDATA", "page");
        handler.startElement("", "div", "div", pageClass);
        if (text != null) {
            handler.characters(text.toCharArray(), 0, text.length());
        }
        handler.endElement("", "div", "div");
    }

    /** A PDF with one page per entry, each holding its text; a {@code null} entry is a blank page. */
    static byte[] pdf(String... pages) throws IOException {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (String text : pages) {
                PDPage page = new PDPage();
                document.addPage(page);
                if (text == null) {
                    continue;
                }
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    content.newLineAtOffset(72, 700);
                    content.showText(text);
                    content.endText();
                }
            }
            document.save(out);
            return out.toByteArray();
        }
    }
}
