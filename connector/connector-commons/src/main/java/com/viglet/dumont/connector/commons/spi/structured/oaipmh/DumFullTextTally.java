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

package com.viglet.dumont.connector.commons.spi.structured.oaipmh;

import java.util.ArrayList;
import java.util.List;

import com.viglet.dumont.connector.commons.text.DumHeapExhaustions;

/**
 * What one harvest's full-text reads came to (roadmap <strong>D384</strong>), for its run record: the
 * pages OCR read and in how many items, the items that named a document and got no text from it,
 * which is what a scanned item looks like with OCR off, and the items whose read ran out of heap
 * (D389).
 */
final class DumFullTextTally {

    private final boolean ocrOn;
    private final DumHeapExhaustions heapExhausted = new DumHeapExhaustions("item");
    private int ocrPages;
    private int ocrItems;
    private int emptyItems;

    DumFullTextTally(boolean ocrOn) {
        this.ocrOn = ocrOn;
    }

    /** An item whose full text was read. */
    synchronized void read(DumFullText text) {
        if (text.ocrPages() > 0) {
            ocrPages += text.ocrPages();
            ocrItems++;
        }
    }

    /** An item that named a document and got no text out of any of them. */
    synchronized void empty() {
        emptyItems++;
    }

    /** An item indexed without its full text because reading it ran out of heap (D389). */
    void heapExhausted(String item) {
        heapExhausted.add(item);
    }

    synchronized List<String> notes() {
        List<String> notes = new ArrayList<>();
        if (ocrPages > 0) {
            notes.add("OCR ran on %d page(s) in %d item(s)".formatted(ocrPages, ocrItems));
        }
        if (emptyItems > 0) {
            notes.add("%d item(s) named a document but gave no text%s".formatted(emptyItems,
                    ocrOn ? "" : "; OCR is off, so a scanned one reads as empty"));
        }
        heapExhausted.note().ifPresent(notes::add);
        return notes;
    }
}
