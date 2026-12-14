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

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.PDF;
import org.apache.tika.parser.ParseContext;

import com.viglet.dumont.connector.commons.text.DumOcrSettings;
import com.viglet.dumont.connector.commons.text.DumTextExtractor;

/**
 * A record's full text as a repository source read it (roadmap <strong>D384</strong>), with how many
 * of its pages had to be OCR'd, so the run record can say what OCR cost.
 *
 * <p>A PDF also keeps its pages (D388), so a source that indexes the text page by page can name the
 * page a search hit matched; a format with no pages, such as DSpace's extracted text, keeps none.
 *
 * @param text     the text, stripped
 * @param ocrPages the pages Tesseract read, 0 when every page had a text layer or OCR was off
 * @param pages    the PDF's pages in order, blank ones included; empty for a format with no pages
 */
public record DumFullText(String text, int ocrPages, List<DumTextExtractor.Page> pages) {

    public DumFullText {
        pages = pages == null ? List.of() : List.copyOf(pages);
    }

    public DumFullText(String text, int ocrPages) {
        this(text, ocrPages, List.of());
    }

    /** Text read without OCR. */
    public static DumFullText of(String text) {
        return new DumFullText(text, 0);
    }

    /**
     * The full text of a page-by-page extraction: its pages joined, as a plain extraction reads them,
     * and the pages themselves when the document has pages to cite.
     *
     * @param paged whether the document is one that has pages (a PDF); otherwise its single "page"
     *              is the whole text and is not kept
     * @throws HeapExhausted when the parse ran out of heap, so the caller can name the item
     */
    static Optional<DumFullText> from(DumTextExtractor.PagedExtraction extraction, boolean paged)
            throws HeapExhausted {
        if (extraction.outcome() == DumTextExtractor.Outcome.OUT_OF_MEMORY) {
            throw new HeapExhausted();
        }
        if (!extraction.hasText()) {
            return Optional.empty();
        }
        return Optional.of(new DumFullText(extraction.text().strip(), ocrPages(extraction.metadata()),
                paged ? extraction.pages() : List.of()));
    }

    /**
     * The pages that hold text, each as one value that starts with its number, e.g. {@code "p. 12: ..."}:
     * Viglet Turing's highlighting returns the value a hit matched, never its position, so the page
     * has to travel inside the value.
     */
    public List<String> pageValues() {
        return pages.stream().filter(page -> !page.text().isBlank())
                .map(page -> "p. " + page.number() + ": " + page.text().strip()).toList();
    }

    /**
     * The parse setup a source's OCR choice means: {@code null} is OCR off, which never invokes
     * Tesseract even where it is installed, so a source that has not turned OCR on indexes exactly
     * what it indexed before Tika's OCR parser shipped with the connector.
     */
    static Consumer<ParseContext> parseSetup(DumOcrSettings ocr) {
        return ocr == null ? DumOcrSettings::disable : ocr::configure;
    }

    /**
     * A document whose parse ran out of heap (roadmap D389). Its text is dropped; the item is still
     * indexed from its metadata and named in the run record, and the harvest goes on.
     */
    public static final class HeapExhausted extends IOException {
        private static final long serialVersionUID = 1L;

        public HeapExhausted() {
            super("the document's text extraction ran out of heap");
        }
    }

    /** The pages Tika's PDF parser OCR'd, as it counts them into the parse's metadata. */
    static int ocrPages(Metadata metadata) {
        Integer pages = metadata.getInt(PDF.OCR_PAGE_COUNT);
        return pages == null ? 0 : pages;
    }
}
