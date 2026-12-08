/*
 * Copyright (C) 2016-2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.viglet.dumont.connector.assets.commons;

import java.util.regex.Pattern;

import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.ocr.TesseractOCRConfig;
import org.apache.tika.parser.pdf.OcrConfig;
import org.apache.tika.parser.pdf.PDFParserConfig;

/**
 * One source's OCR settings (roadmap <strong>D357</strong>), laid over the defaults
 * {@link DumFileUtils} parses with. Every field is optional, and one left {@code null} keeps the
 * default: no inline-image OCR, Tesseract's {@code eng}, the render DPI Tika picks, and Tika's
 * {@code AUTO} thresholds (a page is OCR'd when it has fewer than 10 text-layer characters or more
 * than 10 unmapped ones).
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
     * Lays these settings over the ones {@link DumFileUtils#configure(ParseContext)} put in
     * {@code context}. Called once per parse, after that setup.
     */
    void applyTo(ParseContext context) {
        if (isDefault()) {
            return;
        }
        PDFParserConfig pdfConfig = context.get(PDFParserConfig.class);
        if (pdfConfig == null) {
            pdfConfig = new PDFParserConfig();
            context.set(PDFParserConfig.class, pdfConfig);
        }
        pdfConfig.setExtractInlineImages(Boolean.TRUE.equals(inlineImages));
        OcrConfig ocr = new OcrConfig();
        ocr.setStrategy(OcrConfig.Strategy.AUTO);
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
