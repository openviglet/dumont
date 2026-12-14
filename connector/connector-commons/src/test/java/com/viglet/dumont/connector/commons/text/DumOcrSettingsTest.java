/*
 * Copyright (C) 2016-2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.viglet.dumont.connector.commons.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.ocr.TesseractOCRConfig;
import org.apache.tika.parser.pdf.OcrConfig;
import org.apache.tika.parser.pages.TextPolicy;
import org.apache.tika.parser.pdf.PDFParserConfig;
import org.junit.jupiter.api.Test;

/** One source's OCR settings, read back from the parse context they produce (roadmap D357). */
class DumOcrSettingsTest {

    private static ParseContext parsedWith(DumOcrSettings settings) {
        ParseContext context = new ParseContext();
        DumOcrSettings.configureDefaults(context);
        settings.applyTo(context);
        return context;
    }

    @Test
    void aSourceThatSetsNothingParsesExactlyAsTheDefaults() {
        ParseContext defaults = new ParseContext();
        DumOcrSettings.configureDefaults(defaults);
        PDFParserConfig expected = defaults.get(PDFParserConfig.class);
        TesseractOCRConfig expectedTesseract = defaults.get(TesseractOCRConfig.class);

        ParseContext context = new ParseContext();
        DumOcrSettings.configureDefaults(context);
        PDFParserConfig before = context.get(PDFParserConfig.class);
        TesseractOCRConfig tesseractBefore = context.get(TesseractOCRConfig.class);
        DumOcrSettings.DEFAULTS.applyTo(context);

        assertTrue(DumOcrSettings.DEFAULTS.isDefault());
        assertSame(before, context.get(PDFParserConfig.class));
        assertSame(tesseractBefore, context.get(TesseractOCRConfig.class));
        PDFParserConfig pdf = context.get(PDFParserConfig.class);
        assertEquals(expected.isExtractInlineImages(), pdf.isExtractInlineImages());
        assertEquals(expected.getPages().getText(), pdf.getPages().getText());
        assertEquals(expectedTesseract.getLanguage(), context.get(TesseractOCRConfig.class).getLanguage());
    }

    @Test
    void theMemoryBoundsFollowTheHeapWithinAFloorAndACeiling() {
        long mib = 1024L * 1024;
        assertEquals(32 * mib, DumOcrSettings.maxMainMemoryBytes(512 * mib));
        assertEquals(16 * mib, DumOcrSettings.maxMainMemoryBytes(64 * mib));
        assertEquals(128 * mib, DumOcrSettings.maxMainMemoryBytes(8192 * mib));
        assertTrue(DumOcrSettings.maxImagePixels(512 * mib) > 17_000_000L, "an A3 page at 300 DPI fits 512 MiB");
        assertEquals(10_000_000L, DumOcrSettings.maxImagePixels(64 * mib));
        assertEquals(100_000_000L, DumOcrSettings.maxImagePixels(8192 * mib));
    }

    @Test
    void everyParseSetupSpillsALargePdfToDiskRatherThanHoldingItInHeap() {
        long expected = DumOcrSettings.maxMainMemoryBytes(Runtime.getRuntime().maxMemory());
        ParseContext defaults = new ParseContext();
        DumOcrSettings.configureDefaults(defaults);
        ParseContext disabled = new ParseContext();
        DumOcrSettings.disable(disabled);
        ParseContext custom = parsedWith(new DumOcrSettings(null, null, 300, null, null));

        assertEquals(expected, defaults.get(PDFParserConfig.class).getMaxMainMemoryBytes());
        assertEquals(expected, disabled.get(PDFParserConfig.class).getMaxMainMemoryBytes());
        assertEquals(expected, custom.get(PDFParserConfig.class).getMaxMainMemoryBytes());
        assertEquals(DumOcrSettings.maxImagePixels(Runtime.getRuntime().maxMemory()),
                custom.get(PDFParserConfig.class).getPages().getRender().getMaxImagePixels());
    }

    @Test
    void eachSettingIsReadBackFromTheParseContext() {
        ParseContext context = parsedWith(new DumOcrSettings(true, "por+eng", 400, 50, 3.5f).validate());

        PDFParserConfig pdf = context.get(PDFParserConfig.class);
        assertTrue(pdf.isExtractInlineImages());
        assertEquals(400, pdf.getPages().getRender().getDpi());
        var auto = pdf.getPages().getOcr().getAuto();
        assertEquals(50, auto.getTotalCharsPerPage());
        assertEquals(3.5f, auto.getUnmappedUnicodeCharsPerPage());
        assertEquals("por+eng", context.get(TesseractOCRConfig.class).getLanguage());
    }

    @Test
    void anUnsetThresholdKeepsTikasDefault() {
        OcrConfig.StrategyAuto defaults = new OcrConfig.StrategyAuto();
        ParseContext context = parsedWith(new DumOcrSettings(null, null, null, 80, null));

        var auto = context.get(PDFParserConfig.class).getPages().getOcr().getAuto();
        assertEquals(80, auto.getTotalCharsPerPage());
        assertEquals(defaults.getUnmappedUnicodeCharsPerPage(), auto.getUnmappedUnicodeCharsPerPage());
        assertFalse(context.get(PDFParserConfig.class).isExtractInlineImages());
    }

    @Test
    void aBadValueIsRefusedByName() {
        DumOcrSettings badLanguage = new DumOcrSettings(null, "por;rm -rf", null, null, null);
        DumOcrSettings lowDpi = new DumOcrSettings(null, null, 20, null, null);
        DumOcrSettings negativeMin = new DumOcrSettings(null, null, null, -1, null);
        DumOcrSettings negativeUnmapped = new DumOcrSettings(null, null, null, null, -0.5f);

        IllegalArgumentException language = assertThrows(IllegalArgumentException.class, badLanguage::validate);
        assertTrue(language.getMessage().contains("por;rm -rf"));
        assertThrows(IllegalArgumentException.class, lowDpi::validate);
        assertThrows(IllegalArgumentException.class, negativeMin::validate);
        assertThrows(IllegalArgumentException.class, negativeUnmapped::validate);
    }

    @Test
    void aBlankLanguageIsUnset() {
        DumOcrSettings settings = new DumOcrSettings(false, "  ", null, null, null).normalized();
        assertNull(settings.language());
        assertTrue(settings.isDefault());
    }

    @Test
    void disabledOcrNeverRunsTesseract() {
        ParseContext context = new ParseContext();
        DumOcrSettings.disable(context);

        assertTrue(context.get(TesseractOCRConfig.class).isSkipOcr());
        assertEquals(TextPolicy.EXTRACT, context.get(PDFParserConfig.class).getPages().getText());
        assertFalse(context.get(PDFParserConfig.class).isExtractInlineImages());
    }

    @Test
    void configureLaysTheSettingsOverTheDefaults() {
        ParseContext context = new ParseContext();
        new DumOcrSettings(null, "por", null, null, null).configure(context);

        assertEquals("por", context.get(TesseractOCRConfig.class).getLanguage());
        assertEquals(TextPolicy.AUTO, context.get(PDFParserConfig.class).getPages().getText());
    }
}
