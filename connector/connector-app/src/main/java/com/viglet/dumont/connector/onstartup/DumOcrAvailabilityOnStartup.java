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

package com.viglet.dumont.connector.onstartup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.springframework.boot.ApplicationArguments;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * Says at startup whether OCR can run, and in which languages (roadmap D383). Tika turns its OCR
 * parser off when no {@code tesseract} binary is on the path, and a scanned page then comes back
 * empty with no error, so a container without Tesseract says so here instead of skipping pages
 * silently. Runs {@code tesseract --list-langs} once; it never fails the startup.
 */
@Slf4j
@Component
public class DumOcrAvailabilityOnStartup implements ApplicationRunner {

    private static final long TIMEOUT_SECONDS = 10;

    private final Supplier<Optional<String>> listLanguages;

    @Autowired
    public DumOcrAvailabilityOnStartup() {
        this(DumOcrAvailabilityOnStartup::runListLangs);
    }

    DumOcrAvailabilityOnStartup(Supplier<Optional<String>> listLanguages) {
        this.listLanguages = listLanguages;
    }

    @Override
    public void run(ApplicationArguments args) {
        Availability ocr = describe();
        if (ocr.available()) {
            log.info(ocr.message());
        } else {
            log.warn(ocr.message());
        }
    }

    /** What startup reports: whether OCR runs, and the sentence the log carries. */
    Availability describe() {
        return listLanguages.get().map(DumOcrAvailabilityOnStartup::parseLanguages)
                .map(langs -> new Availability(true,
                        "OCR available: Tesseract with languages " + langs))
                .orElseGet(() -> new Availability(false,
                        "OCR unavailable: no tesseract binary on the path, so images and scanned "
                                + "PDF pages are indexed without their text"));
    }

    record Availability(boolean available, String message) {
    }

    /**
     * The language codes {@code tesseract --list-langs} prints, one per line after a heading such as
     * {@code List of available languages in "/usr/share/tesseract-ocr/5/tessdata/" (3):}.
     */
    static List<String> parseLanguages(String output) {
        return output.lines().map(String::trim)
                .filter(line -> !line.isEmpty() && !line.startsWith("List of available"))
                .filter(line -> line.matches("\\w+"))
                .sorted().toList();
    }

    private static Optional<String> runListLangs() {
        try {
            // Resolved on the PATH on purpose: it is the binary Tika's OCR parser will run.
            Process process = new ProcessBuilder("tesseract", "--list-langs") // NOSONAR java:S4036
                    .redirectErrorStream(true).start();
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return Optional.empty();
            }
            String output = new String(process.getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
            return process.exitValue() == 0 ? Optional.of(output) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
