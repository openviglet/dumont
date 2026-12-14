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

package com.viglet.dumont.connector.probe;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

/**
 * Checks, inside a built image, that the connector plugins find the classes they call at runtime
 * (roadmap D386). Unit tests cannot: Maven puts the whole dependency tree on their classpath, while
 * the image has only {@code dumont-connector.jar} and the shaded plugin jars in {@code /app/libs}.
 *
 * <p>Run it with the image's own launcher and loader path, so the classpath is the one a run gets:
 *
 * <pre>
 * java -Dloader.path=/app/libs -Dloader.main=com.viglet.dumont.connector.probe.DumImageProbe \
 *      -jar /app/app.jar [--require-ocr]
 * </pre>
 *
 * It writes a DOCX and a scanned one-page PDF (an image of text, no text layer) and reads both
 * through the assets plugin's own {@code DumFileUtils}, then loads each JDBC driver the database
 * plugin ships. The scanned page's text is checked when a {@code tesseract} binary is on the path;
 * {@code --require-ocr} makes its absence a failure. Exits non-zero on the first broken check.
 */
public final class DumImageProbe {

    static final String DOCX_TEXT = "Dumont reads Word documents";
    static final String SCANNED_TEXT = "SCANNED PAGE";
    static final String FILE_UTILS = "com.viglet.dumont.connector.assets.commons.DumFileUtils";
    static final List<String> JDBC_DRIVERS = List.of("org.postgresql.Driver",
            "org.mariadb.jdbc.Driver", "oracle.jdbc.OracleDriver");

    private final PrintStream out;
    private final List<String> failures = new ArrayList<>();

    DumImageProbe(PrintStream out) {
        this.out = out;
    }

    public static void main(String[] args) throws IOException {
        boolean requireOcr = List.of(args).contains("--require-ocr");
        DumImageProbe probe = new DumImageProbe(System.out); // NOSONAR java:S106 - a CLI's report
        List<String> failures = probe.run(requireOcr, tesseractOnPath());
        if (!failures.isEmpty()) {
            System.exit(1);
        }
    }

    /** Runs every check and answers what failed; empty means the image is whole. */
    List<String> run(boolean requireOcr, boolean tesseract) throws IOException {
        Path dir = Files.createTempDirectory("dumont-probe");
        try {
            check("DOCX", () -> checkDocx(dir.resolve("probe.docx")));
            if (tesseract) {
                check("scanned PDF (OCR)", () -> checkScannedPdf(dir.resolve("probe-scanned.pdf")));
            } else if (requireOcr) {
                fail("OCR", "no tesseract binary on the path");
            } else {
                out.println("SKIP OCR: no tesseract binary on the path");
            }
            JDBC_DRIVERS.forEach(this::checkDriver);
        } finally {
            try (var files = Files.walk(dir)) {
                files.sorted((a, b) -> b.compareTo(a)).map(Path::toFile).forEach(File::delete);
            }
        }
        out.println(failures.isEmpty() ? "OK image probe" : "FAILED image probe: " + failures);
        return failures;
    }

    private interface Check {
        void run() throws IOException;
    }

    /**
     * Runs one check, reporting what it throws: writing a fixture uses the same libraries as
     * reading it, so a class the image lacks can surface there first.
     */
    private void check(String what, Check check) {
        try {
            check.run();
        } catch (IOException | RuntimeException | LinkageError e) { // NOSONAR java:S1181 - the point
            fail(what, e.toString());
        }
    }

    private void checkDocx(Path file) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(); OutputStream os = Files.newOutputStream(file)) {
            doc.createParagraph().createRun().setText(DOCX_TEXT);
            doc.write(os);
        }
        expectText("DOCX", file, DOCX_TEXT);
    }

    private void checkScannedPdf(Path file) throws IOException {
        BufferedImage page = new BufferedImage(1400, 300, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = page.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, page.getWidth(), page.getHeight());
        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 96));
        g.drawString(SCANNED_TEXT, 60, 190);
        g.dispose();
        try (PDDocument doc = new PDDocument()) {
            PDPage pdfPage = new PDPage(new PDRectangle(page.getWidth(), page.getHeight()));
            doc.addPage(pdfPage);
            PDImageXObject image = LosslessFactory.createFromImage(doc, page);
            try (PDPageContentStream content = new PDPageContentStream(doc, pdfPage)) {
                content.drawImage(image, 0, 0);
            }
            doc.save(file.toFile());
        }
        expectText("scanned PDF (OCR)", file, SCANNED_TEXT);
    }

    /** Reads {@code file} through the assets plugin exactly as a run does, by its own class. */
    private void expectText(String what, Path file, String expected) {
        try {
            Object attributes = Class.forName(FILE_UTILS).getMethod("readFile", File.class)
                    .invoke(null, file.toFile());
            String content = attributes == null ? ""
                    : String.valueOf(attributes.getClass().getMethod("getContent").invoke(attributes));
            if (normalize(content).contains(normalize(expected))) {
                out.println("OK " + what);
            } else {
                fail(what, "text not found, read: " + abbreviate(content));
            }
        } catch (InvocationTargetException e) {
            fail(what, e.getCause().toString());
        } catch (ReflectiveOperationException | LinkageError e) {
            fail(what, e.toString());
        }
    }

    private void checkDriver(String driver) {
        try {
            Class.forName(driver);
            out.println("OK JDBC driver " + driver);
        } catch (ClassNotFoundException | LinkageError e) {
            fail("JDBC driver " + driver, e.toString());
        }
    }

    private void fail(String what, String why) {
        String failure = what + ": " + why;
        failures.add(failure);
        out.println("FAIL " + failure);
    }

    static String normalize(String text) {
        return text.replaceAll("\\s+", " ").trim().toUpperCase(Locale.ROOT);
    }

    private static String abbreviate(String text) {
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() > 200 ? flat.substring(0, 200) + "..." : flat;
    }

    static boolean tesseractOnPath() {
        String path = System.getenv("PATH");
        if (path == null) {
            return false;
        }
        for (String dir : path.split(File.pathSeparator)) {
            if (Files.isExecutable(Path.of(dir, "tesseract"))
                    || Files.isExecutable(Path.of(dir, "tesseract.exe"))) {
                return true;
            }
        }
        return false;
    }
}
