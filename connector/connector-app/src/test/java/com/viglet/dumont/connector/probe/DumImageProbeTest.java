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

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * D386: the probe reports a class the classpath lacks as a failure, never as a crash, and refuses
 * a missing OCR binary only when asked to. connector-app's own test classpath has no assets plugin,
 * which is exactly the situation the probe exists to catch in an image.
 */
class DumImageProbeTest {

    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    private final DumImageProbe probe =
            new DumImageProbe(new PrintStream(buffer, true, StandardCharsets.UTF_8));

    @Test
    void aPluginClassTheClasspathLacksIsReportedAsAFailure() throws IOException {
        List<String> failures = probe.run(false, false);

        assertThat(failures).anyMatch(f -> f.startsWith("DOCX:")
                && f.contains(DumImageProbe.FILE_UTILS));
        assertThat(output()).contains("SKIP OCR").contains("FAILED image probe");
    }

    @Test
    void aMissingTesseractFailsOnlyWhenOcrIsRequired() throws IOException {
        assertThat(probe.run(true, false)).anyMatch(f -> f.startsWith("OCR:"));
    }

    @Test
    void theTextComparisonIgnoresCaseAndLineBreaks() {
        assertThat(DumImageProbe.normalize("Scanned\n  page "))
                .isEqualTo(DumImageProbe.normalize(DumImageProbe.SCANNED_TEXT));
    }

    private String output() {
        return buffer.toString(StandardCharsets.UTF_8);
    }
}
