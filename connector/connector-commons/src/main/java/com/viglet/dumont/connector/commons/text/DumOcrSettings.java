/*
 * Copyright (C) 2016-2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.viglet.dumont.connector.commons.text;

import java.util.regex.Pattern;

import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.ocr.TesseractOCRConfig;
import org.apache.tika.parser.pdf.OcrConfig;
import org.apache.tika.parser.pdf.PDFParserConfig;

/**
 * One source's OCR settings (roadmap <strong>D357</strong>), laid over the defaults
 * {@link #configureDefaults(ParseContext)} sets. Every field is optional, and one left {@code null}
 * keeps the default: no inline-image OCR, Tesseract's {@code eng}, the render DPI Tika picks, and
 * Tika's {@code AUTO} thresholds (a page is OCR'd when it has fewer than 10 text-layer characters or
 * more than 10 unmapped ones). Lives beside {@link DumTextExtractor} (D384) so every source that
 * reads a file, assets and repository sources alike, takes the same settings.
 *
 * @param inlineImages            OCR each image placed inside a PDF page as well, for documents
 *                                whose text lives only in pictures beside a text layer
 * @param language                Tesseract language codes joined by {@code +}, e.g. {@code por+eng}
 * @param dpi                     the resolution a page is rendered at before OCR
 * @param minCharsPerPage         a page with fewer text-layer characters than this is OCR'd
 * @param maxUnmappedCharsPerPage a page with more characters than this that do not map to Unicode
 *                                is OCR'd
 */
public record DumOcrSettings(Boolean inlineImages, String language, Integer dpi, Integer minCharsPerPage,
        Float maxUnmappedCharsPerPage) {

    /** No setting of its own: the defaults. */
    public static final DumOcrSettings DEFAULTS = new DumOcrSettings(null, null, null, null, null);

    /** The lowest and highest render resolution accepted. */
    public static final int MIN_DPI = 72;
    public static final int MAX_DPI = 1200;

    private static final long MIB = 1024L * 1024;

    private static final Pattern LANGUAGE = Pattern.compile("[A-Za-z_]+(\\+[A-Za-z_]+)*");

    /** Whether nothing here differs from the defaults. */
    public boolean isDefault() {
        return !Boolean.TRUE.equals(inlineImages) && language == null && dpi == null && minCharsPerPage == null
                && maxUnmappedCharsPerPage == null;
    }

    /**
     * Refuses a value Tika would reject or misread, naming it, so a source is refused on save
     * rather than failing every file on its next run.
     *
     * @throws IllegalArgumentException naming the first value that is out of range
     */
    public DumOcrSettings validate() {
        if (language != null && !LANGUAGE.matcher(language).matches()) {
            throw new IllegalArgumentException(
                    "OCR language '%s' is not Tesseract language codes joined by '+', e.g. por+eng".formatted(language));
        }
        if (dpi != null && (dpi < MIN_DPI || dpi > MAX_DPI)) {
            throw new IllegalArgumentException(
                    "OCR DPI %d is outside %d-%d".formatted(dpi, MIN_DPI, MAX_DPI));
        }
        if (minCharsPerPage != null && minCharsPerPage < 0) {
            throw new IllegalArgumentException("OCR minimum characters per page cannot be negative");
        }
        if (maxUnmappedCharsPerPage != null && maxUnmappedCharsPerPage < 0) {
            throw new IllegalArgumentException("OCR maximum unmapped characters per page cannot be negative");
        }
        return this;
    }

    /** These settings, with blank text read as unset. */
    public DumOcrSettings normalized() {
        String lang = language == null || language.isBlank() ? null : language.strip();
        return new DumOcrSettings(inlineImages, lang, dpi, minCharsPerPage, maxUnmappedCharsPerPage);
    }

    /**
     * OCR decided page by page (D357): a PDF page is rendered and OCR'd only when its text layer is
     * short or mostly unmapped Unicode, which is Tika's {@code AUTO} strategy. Images embedded in a
     * page are not extracted, so the logo, signature and stamps of a born-digital document are not
     * OCR'd one by one; a scanned page still is, as a whole page.
     */
    public static void configureDefaults(ParseContext context) {
        PDFParserConfig pdfConfig = boundedPdfConfig();
        pdfConfig.setExtractInlineImages(false);
        pdfConfig.setOcr(boundedOcr());
        context.set(TesseractOCRConfig.class, new TesseractOCRConfig());
        context.set(PDFParserConfig.class, pdfConfig);
    }

    /**
     * No OCR at all (D384): no page is rendered for it and Tesseract is never invoked, whether or not
     * it is installed. What a source that has not turned OCR on parses with, so installing Tesseract
     * on the host never changes what such a source indexes.
     */
    public static void disable(ParseContext context) {
        PDFParserConfig pdfConfig = boundedPdfConfig();
        pdfConfig.setExtractInlineImages(false);
        OcrConfig ocr = new OcrConfig();
        ocr.setStrategy(OcrConfig.Strategy.NO_OCR);
        pdfConfig.setOcr(ocr);
        TesseractOCRConfig tesseract = new TesseractOCRConfig();
        tesseract.setSkipOcr(true);
        context.set(TesseractOCRConfig.class, tesseract);
        context.set(PDFParserConfig.class, pdfConfig);
    }

    /**
     * The most of one PDF PDFBox keeps in the heap before it spills to a scratch file (roadmap
     * D389): a sixteenth of the heap, between 16 and 128 MiB. Tika's own default is 512 MiB, which
     * is most of a small heap for one document.
     */
    static long maxMainMemoryBytes(long maxHeap) {
        return Math.clamp(maxHeap / 16, 16L * MIB, 128L * MIB);
    }

    /**
     * The largest page image rendered for OCR, in pixels (roadmap D389): a page that would render
     * larger is skipped by Tika rather than drawn. A greyscale page costs about a byte a pixel and is
     * drawn and encoded beside a copy, so the cap is a twenty-fourth of the heap, between 10 and 100
     * million pixels: an A3 scan at 300 DPI (17.4 million) fits a 512 MiB heap (22 million).
     */
    static long maxImagePixels(long maxHeap) {
        return Math.clamp(maxHeap / 24, 10_000_000L, 100_000_000L);
    }

    private static PDFParserConfig boundedPdfConfig() {
        PDFParserConfig pdfConfig = new PDFParserConfig();
        pdfConfig.setMaxMainMemoryBytes(maxMainMemoryBytes(Runtime.getRuntime().maxMemory()));
        return pdfConfig;
    }

    private static OcrConfig boundedOcr() {
        OcrConfig ocr = new OcrConfig();
        ocr.setStrategy(OcrConfig.Strategy.AUTO);
        ocr.setMaxImagePixels(maxImagePixels(Runtime.getRuntime().maxMemory()));
        return ocr;
    }

    /** The defaults, then these settings over them: one parse's whole OCR setup. */
    public void configure(ParseContext context) {
        configureDefaults(context);
        applyTo(context);
    }

    /**
     * Lays these settings over the ones {@link #configureDefaults(ParseContext)} put in
     * {@code context}. Called once per parse, after that setup.
     */
    public void applyTo(ParseContext context) {
        if (isDefault()) {
            return;
        }
        PDFParserConfig pdfConfig = context.get(PDFParserConfig.class);
        if (pdfConfig == null) {
            pdfConfig = boundedPdfConfig();
            context.set(PDFParserConfig.class, pdfConfig);
        }
        pdfConfig.setExtractInlineImages(Boolean.TRUE.equals(inlineImages));
        OcrConfig ocr = boundedOcr();
        if (dpi != null) {
            ocr.setDpi(dpi);
        }
        if (minCharsPerPage != null || maxUnmappedCharsPerPage != null) {
            OcrConfig.StrategyAuto defaults = new OcrConfig.StrategyAuto();
            ocr.setStrategyAuto(new OcrConfig.StrategyAuto(
                    maxUnmappedCharsPerPage != null ? maxUnmappedCharsPerPage
                            : defaults.getUnmappedUnicodeCharsPerPage(),
                    minCharsPerPage != null ? minCharsPerPage : defaults.getTotalCharsPerPage()));
        }
        pdfConfig.setOcr(ocr);
        if (language != null) {
            TesseractOCRConfig tesseract = new TesseractOCRConfig();
            tesseract.setLanguage(language);
            context.set(TesseractOCRConfig.class, tesseract);
        }
    }
}
