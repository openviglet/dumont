/*
 * Copyright (C) 2016-2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.viglet.dumont.connector.assets.commons;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.PDF;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.ocr.TesseractOCRConfig;
import org.apache.tika.parser.pdf.PDFParserConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import com.viglet.dumont.commons.file.DumFileAttributes;

class DumFileUtilsTest {

    private static final String TEXT = "Dumont data exchange platform sample content.";

    private File writeText(Path dir, String name) throws Exception {
        File file = dir.resolve(name).toFile();
        Files.writeString(file.toPath(), TEXT, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void readFileReturnsNullWhenMissing() {
        assertThat(DumFileUtils.readFile("does-not-exist-" + System.nanoTime() + ".txt")).isNull();
    }

    @Test
    void readFileParsesExistingTextFile(@TempDir Path dir) throws Exception {
        DumTikaFileAttributes attrs = DumFileUtils.readFile(writeText(dir, "sample.txt"));

        assertThat(attrs).isNotNull();
        assertThat(attrs.getContent()).contains("Dumont");
        assertThat(attrs.getMetadata()).isNotNull();
    }

    @Test
    void parseFileFromMultipartExtractsContent() {
        MockMultipartFile multipart = new MockMultipartFile("file", "doc.txt", "text/plain",
                TEXT.getBytes(StandardCharsets.UTF_8));

        DumTikaFileAttributes attrs = DumFileUtils.parseFile(multipart);

        assertThat(attrs).isNotNull();
        assertThat(attrs.getContent()).contains("platform");
    }

    @Test
    void documentToTextMapsMultipartAttributes() {
        MockMultipartFile multipart = new MockMultipartFile("file", "report.txt", "text/plain",
                TEXT.getBytes(StandardCharsets.UTF_8));

        DumFileAttributes attrs = DumFileUtils.documentToText(multipart);

        assertThat(attrs.getName()).isEqualTo("report.txt");
        assertThat(attrs.getExtension()).isEqualTo("txt");
        assertThat(attrs.getContent()).contains("Dumont");
        assertThat(attrs.getLastModified()).isNotNull();
        assertThat(attrs.getMetadata()).isNotEmpty();
    }

    @Test
    void parseDocumentReadsStreamContent() throws Exception {
        Optional<String> content =
                DumFileUtils.parseDocument(new ByteArrayInputStream(TEXT.getBytes(StandardCharsets.UTF_8)));

        assertThat(content).isPresent();
        assertThat(content.get()).contains("exchange");
    }

    @Test
    void urlContentToTextBlocksNonHttpProtocol(@TempDir Path dir) throws Exception {
        URL fileUrl = writeText(dir, "blocked.txt").toURI().toURL();

        DumFileAttributes attrs = DumFileUtils.urlContentToText(fileUrl);

        // file:// is not http/https -> SSRF guard blocks it -> empty attributes.
        assertThat(attrs.getContent()).isNull();
    }

    @Test
    void urlContentToTextBlocksLoopbackHost() throws Exception {
        DumFileAttributes attrs =
                DumFileUtils.urlContentToText(java.net.URI.create("http://127.0.0.1/secret").toURL());

        assertThat(attrs.getContent()).isNull();
    }

    @Test
    void ocrIsLeftToThePageAndInlineImagesAreNotExtracted() {
        ParseContext context = new ParseContext();

        DumFileUtils.configure(context);

        // D357: every image in a born-digital PDF used to go through OCR on its own.
        assertThat(context.get(PDFParserConfig.class).isExtractInlineImages()).isFalse();
        assertThat(context.get(TesseractOCRConfig.class)).isNotNull();
    }

    @Test
    void aBornDigitalPdfWithAnImageKeepsItsTextAndRunsNoOcr(@TempDir Path dir) throws Exception {
        File file = dir.resolve("contract.pdf").toFile();
        Files.write(file.toPath(), pdfWithLogo("Clause one of a born-digital contract"));

        DumTikaFileAttributes attrs = DumFileUtils.readFile(file);

        assertThat(attrs.getContent()).contains("Clause one of a born-digital contract");
        assertThat(attrs.getOcrPageCount()).as("a page with a text layer is not OCR'd").isZero();
    }

    @Test
    void ocrPageCountReadsWhatTikaRecorded() {
        Metadata metadata = new Metadata();
        metadata.set(PDF.OCR_PAGE_COUNT, 3);

        assertThat(new DumTikaFileAttributes(null, "", metadata).getOcrPageCount()).isEqualTo(3);
        assertThat(new DumTikaFileAttributes(null, "", new Metadata()).getOcrPageCount()).isZero();
        assertThat(new DumTikaFileAttributes(null, "", null).getOcrPageCount()).isZero();
    }

    @Test
    void documentToTextParsesTheUploadOnce() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        MockMultipartFile multipart = new MockMultipartFile("file", "report.txt", "text/plain",
                TEXT.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public InputStream getInputStream() throws IOException {
                reads.incrementAndGet();
                return super.getInputStream();
            }
        };

        DumFileUtils.documentToText(multipart);

        assertThat(reads).hasValue(1);
    }

    /** A one-page PDF with a text layer and a small image, the way a contract carries a logo. */
    private static byte[] pdfWithLogo(String text) throws IOException {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            BufferedImage logo = new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB);
            PDImageXObject image = LosslessFactory.createFromImage(document, logo);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(image, 72, 720, 40, 40);
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(72, 680);
                content.showText(text);
                content.endText();
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    @Test
    void constructorIsNotInstantiable() throws Exception {
        Constructor<DumFileUtils> ctor = DumFileUtils.class.getDeclaredConstructor();
        ctor.setAccessible(true);

        assertThatThrownBy(ctor::newInstance).isInstanceOf(InvocationTargetException.class)
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }
}
