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

import java.util.function.Consumer;

import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.PDF;
import org.apache.tika.parser.ParseContext;

import com.viglet.dumont.connector.commons.text.DumOcrSettings;

/**
 * A record's full text as a repository source read it (roadmap <strong>D384</strong>), with how many
 * of its pages had to be OCR'd, so the run record can say what OCR cost.
 *
 * @param text     the text, stripped
 * @param ocrPages the pages Tesseract read, 0 when every page had a text layer or OCR was off
 */
public record DumFullText(String text, int ocrPages) {

    /** Text read without OCR. */
    public static DumFullText of(String text) {
        return new DumFullText(text, 0);
    }

    /**
     * The parse setup a source's OCR choice means: {@code null} is OCR off, which never invokes
     * Tesseract even where it is installed, so a source that has not turned OCR on indexes exactly
     * what it indexed before Tika's OCR parser shipped with the connector.
     */
    static Consumer<ParseContext> parseSetup(DumOcrSettings ocr) {
        return ocr == null ? DumOcrSettings::disable : ocr::configure;
    }

    /** The pages Tika's PDF parser OCR'd, as it counts them into the parse's metadata. */
    static int ocrPages(Metadata metadata) {
        Integer pages = metadata.getInt(PDF.OCR_PAGE_COUNT);
        return pages == null ? 0 : pages;
    }
}
