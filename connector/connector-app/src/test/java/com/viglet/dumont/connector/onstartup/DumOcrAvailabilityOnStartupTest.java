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

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.Test;

/** D383: startup names the OCR languages installed, or says OCR cannot run. */
class DumOcrAvailabilityOnStartupTest {

    private static final String LIST_LANGS = """
            List of available languages in "/usr/share/tesseract-ocr/5/tessdata/" (3):
            por
            eng
            osd
            """;

    @Test
    void namesTheInstalledLanguagesInOrder() {
        assertThat(DumOcrAvailabilityOnStartup.parseLanguages(LIST_LANGS))
                .containsExactly("eng", "osd", "por");
    }

    @Test
    void aTesseractOnThePathIsReportedAvailableWithItsLanguages() {
        var ocr = new DumOcrAvailabilityOnStartup(() -> Optional.of(LIST_LANGS)).describe();

        assertThat(ocr.available()).isTrue();
        assertThat(ocr.message()).isEqualTo("OCR available: Tesseract with languages [eng, osd, por]");
    }

    @Test
    void noTesseractIsReportedUnavailable() {
        var ocr = new DumOcrAvailabilityOnStartup(Optional::empty).describe();

        assertThat(ocr.available()).isFalse();
        assertThat(ocr.message()).startsWith("OCR unavailable: no tesseract binary");
    }
}
