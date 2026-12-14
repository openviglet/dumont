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

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.apache.tika.exception.TikaException;
import org.apache.tika.exception.WriteLimitReachedException;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.PDF;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.sax.BodyContentHandler;
import org.xml.sax.Attributes;
import org.xml.sax.ContentHandler;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import lombok.extern.slf4j.Slf4j;

/**
 * Apache Tika text extraction with a size cap (roadmap <strong>D315</strong>), the one every
 * connector that turns a document into text goes through: the assets connector for its files, the
 * OAI-PMH source for a record's full-text PDF.
 *
 * <p>
 * <strong>Two caps.</strong> A document larger than {@link #maxBytes()} is not parsed at all — a
 * truncated PDF or Office file does not parse, so reading half of one buys nothing — and is
 * reported {@link Outcome#TOO_LARGE}. Text past {@link #maxChars()} characters is cut there and the
 * extraction is {@link Outcome#TRUNCATED}: what was read is kept. The defaults,
 * {@value #DEFAULT_MAX_BYTES} bytes (100 MiB) and {@value #DEFAULT_MAX_CHARS} characters, are
 * generous on purpose: they exist to stop one runaway document from exhausting the heap, not to
 * trim ordinary ones.
 *
 * <p>
 * Which formats parse is whatever Tika parser modules are on the classpath: connector-commons
 * brings the PDF one; a module that reads Office files or runs OCR adds those itself.
 *
 * <p>
 * <strong>Pages</strong> (roadmap <strong>D356</strong>). {@link #extractPages(Path)} keeps the
 * page boundaries {@link #extract(Path)} drops: a PDF comes back one {@link Page} per page, so a
 * consumer can read only the first pages, cite the page a value came from, or see which pages
 * had no text layer. The split follows the {@code <div class="page">} Tika's PDF parser emits; a
 * page holding more text than its text layer had, which is what Tika's own OCR added, is
 * {@link PageSource#OCR}. A format with no page structure (Office, plain text) is one page. The
 * character cap counts across pages, and the caps and outcomes are the same as {@code extract}.
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
@Slf4j
public final class DumTextExtractor {

    /** The default byte cap: 100 MiB. */
    public static final long DEFAULT_MAX_BYTES = 100L * 1024 * 1024;
    /** The default character cap: ten million characters. */
    public static final int DEFAULT_MAX_CHARS = 10_000_000;

    private final long maxBytes;
    private final int maxChars;
    private final Consumer<ParseContext> contextSetup;
    private final Supplier<Parser> parsers;

    private DumTextExtractor(Builder builder) {
        this.maxBytes = builder.maxBytes;
        this.maxChars = builder.maxChars;
        this.contextSetup = builder.contextSetup;
        this.parsers = builder.parsers;
    }

    /** An extractor with the default caps. */
    public static DumTextExtractor withDefaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public long maxBytes() {
        return maxBytes;
    }

    public int maxChars() {
        return maxChars;
    }

    /** Extracts a file, refusing it up front when it is larger than the byte cap. */
    public Extraction extract(Path file) {
        return extract(file, new Metadata(), context -> {
        });
    }

    /**
     * Extracts a file into {@code metadata}.
     *
     * @param perCall applied to this call's parse context after the extractor's own setup, e.g. to
     *                register an embedded-document extractor that collects into a local buffer
     */
    public Extraction extract(Path file, Metadata metadata, Consumer<ParseContext> perCall) {
        try {
            long size = Files.size(file);
            if (size > maxBytes) {
                log.info("Not extracting {}: {} bytes is over the cap of {}", file.getFileName(), size, maxBytes);
                return new Extraction("", metadata, Outcome.TOO_LARGE);
            }
            try (TikaInputStream stream = TikaInputStream.get(file, metadata)) {
                return parse(stream, metadata, perCall, null);
            }
        } catch (IOException e) {
            log.warn("Text extraction of {} failed: {}", file.getFileName(), e.getMessage());
            return new Extraction("", metadata, Outcome.FAILED);
        }
    }

    /** Extracts a stream, stopping as {@link Outcome#TOO_LARGE} once it passes the byte cap. */
    public Extraction extract(InputStream input) {
        return extract(input, new Metadata(), context -> {
        });
    }

    /**
     * Extracts a stream into {@code metadata}. The stream is read, not closed.
     *
     * @param perCall applied to this call's parse context after the extractor's own setup
     */
    public Extraction extract(InputStream input, Metadata metadata, Consumer<ParseContext> perCall) {
        Bounded bounded = new Bounded(input, maxBytes);
        try (TikaInputStream stream = TikaInputStream.get(bounded, metadata)) {
            return parse(stream, metadata, perCall, bounded);
        } catch (IOException e) {
            return failed(metadata, bounded, e);
        }
    }

    private Extraction parse(TikaInputStream stream, Metadata metadata, Consumer<ParseContext> perCall,
            Bounded bounded) {
        BodyContentHandler handler = new BodyContentHandler(maxChars);
        Outcome outcome = run(stream, handler, metadata, perCall, bounded);
        return new Extraction(outcome.read() ? handler.toString() : "", metadata, outcome);
    }

    /** Extracts a file page by page, refusing it up front when it is larger than the byte cap. */
    public PagedExtraction extractPages(Path file) {
        return extractPages(file, new Metadata(), context -> {
        });
    }

    /**
     * Extracts a file page by page into {@code metadata}.
     *
     * @param perCall applied to this call's parse context after the extractor's own setup
     */
    public PagedExtraction extractPages(Path file, Metadata metadata, Consumer<ParseContext> perCall) {
        try {
            long size = Files.size(file);
            if (size > maxBytes) {
                log.info("Not extracting {}: {} bytes is over the cap of {}", file.getFileName(), size, maxBytes);
                return new PagedExtraction(List.of(), metadata, Outcome.TOO_LARGE);
            }
            try (TikaInputStream stream = TikaInputStream.get(file, metadata)) {
                return parsePages(stream, metadata, perCall, null);
            }
        } catch (IOException e) {
            log.warn("Text extraction of {} failed: {}", file.getFileName(), e.getMessage());
            return new PagedExtraction(List.of(), metadata, Outcome.FAILED);
        }
    }

    /** Extracts a stream page by page, stopping as {@link Outcome#TOO_LARGE} past the byte cap. */
    public PagedExtraction extractPages(InputStream input) {
        return extractPages(input, new Metadata(), context -> {
        });
    }

    /**
     * Extracts a stream page by page into {@code metadata}. The stream is read, not closed.
     *
     * @param perCall applied to this call's parse context after the extractor's own setup
     */
    public PagedExtraction extractPages(InputStream input, Metadata metadata, Consumer<ParseContext> perCall) {
        Bounded bounded = new Bounded(input, maxBytes);
        try (TikaInputStream stream = TikaInputStream.get(bounded, metadata)) {
            return parsePages(stream, metadata, perCall, bounded);
        } catch (IOException e) {
            return new PagedExtraction(List.of(), metadata, failedOutcome(bounded, e));
        }
    }

    private PagedExtraction parsePages(TikaInputStream stream, Metadata metadata, Consumer<ParseContext> perCall,
            Bounded bounded) {
        PageHandler handler = new PageHandler(maxChars);
        Outcome outcome = run(stream, handler, metadata, perCall, bounded);
        return new PagedExtraction(outcome.read() ? handler.pages(metadata) : List.of(), metadata, outcome);
    }

    /** One parse into {@code handler}, answering how it ended; the handler holds what was read. */
    private Outcome run(TikaInputStream stream, ContentHandler handler, Metadata metadata,
            Consumer<ParseContext> perCall, Bounded bounded) {
        Parser parser = parsers.get();
        ParseContext context = new ParseContext();
        context.set(Parser.class, parser);
        contextSetup.accept(context);
        perCall.accept(context);
        try {
            parser.parse(stream, handler, metadata, context);
            return Outcome.COMPLETE;
        } catch (SAXException e) {
            if (WriteLimitReachedException.isWriteLimitReached(e)) {
                return Outcome.TRUNCATED;
            }
            return failedOutcome(bounded, e);
        } catch (IOException | TikaException e) {
            return failedOutcome(bounded, e);
        } catch (OutOfMemoryError e) { // NOSONAR java:S1181 - one document's parse, dropped and reported (D389)
            log.warn("Text extraction ran out of heap; the document's text is dropped");
            return Outcome.OUT_OF_MEMORY;
        }
    }

    private Extraction failed(Metadata metadata, Bounded bounded, Exception e) {
        return new Extraction("", metadata, failedOutcome(bounded, e));
    }

    private Outcome failedOutcome(Bounded bounded, Exception e) {
        if (bounded != null && bounded.exceeded) {
            log.info("Not extracting a stream over the cap of {} bytes", maxBytes);
            return Outcome.TOO_LARGE;
        }
        log.warn("Text extraction failed: {}", e.getMessage());
        return Outcome.FAILED;
    }

    /** How an extraction ended. */
    public enum Outcome {
        /** The whole document was read. */
        COMPLETE,
        /** The text reached the character cap and was cut there. */
        TRUNCATED,
        /** The document was over the byte cap and was not parsed. */
        TOO_LARGE,
        /** The document could not be read or parsed. */
        FAILED,
        /**
         * The parse ran out of heap (roadmap D389), typically rendering a scanned page for OCR: what
         * it had read is dropped with the rest of the parse, so the caller can go on to the next
         * document and say which one this was.
         */
        OUT_OF_MEMORY;

        /** Whether the parse produced text worth keeping, all of it or up to the cap. */
        boolean read() {
            return this == COMPLETE || this == TRUNCATED;
        }
    }

    /** Where a page's text came from. */
    public enum PageSource {
        /** The page's own text layer. */
        TEXT_LAYER,
        /** Tika's OCR of the page, alone or beside a text layer. */
        OCR,
        /** Nothing: no text layer and no OCR. */
        NONE
    }

    /**
     * One page of a document.
     *
     * @param number the page's number, from 1
     * @param text   the page's text, empty when it has none
     * @param source where the text came from
     */
    public record Page(int number, String text, PageSource source) {
    }

    /**
     * One extraction, page by page.
     *
     * @param pages    the pages in order; empty when nothing was read
     * @param metadata what Tika read about the document
     * @param outcome  how it ended; {@link Outcome#TRUNCATED} cuts the last page kept and drops
     *                 the pages after it
     */
    public record PagedExtraction(List<Page> pages, Metadata metadata, Outcome outcome) {

        public PagedExtraction {
            pages = List.copyOf(pages);
        }

        /** Whether any page has text, the document complete or cut at the character cap. */
        public boolean hasText() {
            return outcome.read() && pages.stream().anyMatch(page -> !page.text().isBlank());
        }

        /** The pages' text joined in order, as {@code extract} would have read it. */
        public String text() {
            StringBuilder text = new StringBuilder();
            pages.forEach(page -> text.append(page.text()));
            return text.toString();
        }
    }

    /**
     * Splits Tika's XHTML stream at each {@code <div class="page">}. Text inside the body but
     * outside any page (a format with no pages, or what a PDF writes after its last page) goes to
     * the page being written, opening page 1 when none is; a page opened that way and still blank
     * becomes the first real page rather than a page of its own.
     *
     * <p>
     * Tika 4 writes a page's OCR text into the same page, with no marker of its own, but it counts
     * each page's text-layer characters in {@code pdf:chars-per-page}. So a page is
     * {@link PageSource#OCR} when it holds more non-space text than its text layer had (none at
     * all, for a scanned page), which is the text Tika's OCR added.
     */
    static final class PageHandler extends DefaultHandler {
        private static final String DIV = "div";
        private static final String CLASS = "class";

        private final int maxChars;
        private final List<Buffer> pages = new ArrayList<>();
        private Buffer current;
        private boolean inBody;
        private int written;

        PageHandler(int maxChars) {
            this.maxChars = maxChars;
        }

        /** The pages read, each sourced against the text-layer counts Tika left in {@code metadata}. */
        List<Page> pages(Metadata metadata) {
            String[] textLayer = metadata == null ? new String[0] : metadata.getValues(PDF.CHARACTERS_PER_PAGE);
            List<Page> out = new ArrayList<>(pages.size());
            for (int i = 0; i < pages.size(); i++) {
                Integer chars = i < textLayer.length ? parseCount(textLayer[i]) : null;
                out.add(pages.get(i).page(i + 1, chars));
            }
            return out;
        }

        private static Integer parseCount(String value) {
            try {
                return value == null ? null : Integer.valueOf(value.strip());
            } catch (NumberFormatException e) {
                return null;
            }
        }

        @Override
        public void startElement(String uri, String localName, String qName, Attributes atts) {
            String name = name(localName, qName);
            if ("body".equals(name)) {
                inBody = true;
            } else if (DIV.equals(name) && "page".equals(atts.getValue(CLASS))) {
                startPage();
            }
        }

        @Override
        public void endElement(String uri, String localName, String qName) {
            if ("body".equals(name(localName, qName))) {
                inBody = false;
            }
        }

        @Override
        public void characters(char[] ch, int start, int length) throws SAXException {
            write(ch, start, length);
        }

        @Override
        public void ignorableWhitespace(char[] ch, int start, int length) throws SAXException {
            write(ch, start, length);
        }

        private void write(char[] ch, int start, int length) throws SAXException {
            if (!inBody || length <= 0) {
                return;
            }
            if (current == null) {
                current = new Buffer(true);
                pages.add(current);
            }
            int room = maxChars - written;
            int kept = Math.min(length, room);
            current.text.append(ch, start, kept);
            written += kept;
            if (kept < length) {
                throw new WriteLimitReachedException(maxChars);
            }
        }

        private void startPage() {
            if (current != null && current.implicit && current.text.toString().isBlank()) {
                current.implicit = false;
                return;
            }
            current = new Buffer(false);
            pages.add(current);
        }

        private static String name(String localName, String qName) {
            return localName == null || localName.isEmpty() ? qName : localName;
        }

        private static final class Buffer {
            private final StringBuilder text = new StringBuilder();
            private boolean implicit;

            Buffer(boolean implicit) {
                this.implicit = implicit;
            }

            /**
             * @param textLayer the characters this page's text layer held, or {@code null} when
             *                  Tika did not count them (a format with no text layer of its own)
             */
            Page page(int number, Integer textLayer) {
                String value = text.toString();
                long visible = value.codePoints().filter(c -> !Character.isWhitespace(c)).count();
                PageSource source = PageSource.TEXT_LAYER;
                if (visible == 0) {
                    source = PageSource.NONE;
                } else if (textLayer != null && visible > textLayer) {
                    source = PageSource.OCR;
                }
                return new Page(number, value, source);
            }
        }
    }

    /**
     * One extraction.
     *
     * @param text     the extracted text; empty when nothing was read
     * @param metadata what Tika read about the document
     * @param outcome  how it ended
     */
    public record Extraction(String text, Metadata metadata, Outcome outcome) {

        /** Whether any text came out, complete or cut at the character cap. */
        public boolean hasText() {
            return outcome.read() && !text.isBlank();
        }
    }

    /** Reads a stream until it passes the byte cap, then fails the read. */
    private static final class Bounded extends FilterInputStream {
        private final long max;
        private long count;
        private boolean exceeded;

        Bounded(InputStream in, long max) {
            super(in);
            this.max = max;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                count(1);
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int n = super.read(buffer, offset, length);
            if (n > 0) {
                count(n);
            }
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            long skipped = super.skip(n);
            count(skipped);
            return skipped;
        }

        @Override
        public void close() {
            // The caller owns the stream; Tika closing its wrapper must not close it.
        }

        private void count(long n) throws IOException {
            count += n;
            if (count > max) {
                exceeded = true;
                throw new IOException("over the cap of %d bytes".formatted(max));
            }
        }
    }

    public static final class Builder {
        private long maxBytes = DEFAULT_MAX_BYTES;
        private int maxChars = DEFAULT_MAX_CHARS;
        private Consumer<ParseContext> contextSetup = context -> {
        };
        private Supplier<Parser> parsers = AutoDetectParser::new;

        private Builder() {
        }

        /** The parser each call runs, in place of format detection: for tests in this package. */
        Builder parser(Supplier<Parser> parsers) {
            this.parsers = parsers;
            return this;
        }

        /** The largest document parsed, in bytes; anything larger is {@link Outcome#TOO_LARGE}. */
        public Builder maxBytes(long maxBytes) {
            if (maxBytes <= 0) {
                throw new IllegalArgumentException("maxBytes must be positive");
            }
            this.maxBytes = maxBytes;
            return this;
        }

        /** The most characters kept; the rest is cut and the extraction is {@link Outcome#TRUNCATED}. */
        public Builder maxChars(int maxChars) {
            if (maxChars <= 0) {
                throw new IllegalArgumentException("maxChars must be positive");
            }
            this.maxChars = maxChars;
            return this;
        }

        /** Parser configuration every call shares, such as OCR or PDF settings. */
        public Builder context(Consumer<ParseContext> contextSetup) {
            this.contextSetup = contextSetup == null ? context -> {
            } : contextSetup;
            return this;
        }

        public DumTextExtractor build() {
            return new DumTextExtractor(this);
        }
    }
}
