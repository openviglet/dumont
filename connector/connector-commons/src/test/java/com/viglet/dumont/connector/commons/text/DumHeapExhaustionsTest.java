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

package com.viglet.dumont.connector.commons.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

/** D389: the run record's line for the documents indexed without their text. */
class DumHeapExhaustionsTest {

    @Test
    void noDocumentMeansNoLine() {
        assertEquals(Optional.empty(), new DumHeapExhaustions("file").note());
    }

    @Test
    void theLineNamesTheFirstDocumentsAndCountsTheRest() {
        DumHeapExhaustions exhaustions = new DumHeapExhaustions("file");
        exhaustions.add("/data/scan.pdf");
        assertEquals("1 file(s) ran out of memory reading their text and were indexed without it: "
                + "/data/scan.pdf; raise the heap or lower the OCR DPI", exhaustions.note().orElseThrow());

        for (int i = 2; i <= DumHeapExhaustions.MAX_NAMED + 3; i++) {
            exhaustions.add("/data/scan" + i + ".pdf");
        }
        String note = exhaustions.note().orElseThrow();
        assertTrue(note.startsWith("13 file(s) ran out of memory"), note);
        assertTrue(note.contains("/data/scan10.pdf and 3 more;"), note);
        assertFalse(note.contains("scan11"), note);
    }
}
