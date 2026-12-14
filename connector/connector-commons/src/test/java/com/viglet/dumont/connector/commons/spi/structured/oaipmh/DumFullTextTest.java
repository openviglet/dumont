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
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.PDF;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.ocr.TesseractOCRConfig;
import org.apache.tika.parser.pages.TextPolicy;
import org.apache.tika.parser.pdf.PDFParserConfig;
import org.junit.jupiter.api.Test;

import com.viglet.dumont.connector.commons.text.DumOcrSettings;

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
}
