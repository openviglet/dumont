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

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The documents one run indexed without their text because extracting it ran out of heap (roadmap
 * <strong>D389</strong>), for the run record: every connector that reads files states it the same
 * way. The first {@value #MAX_NAMED} are named and the rest counted, so a run that meets thousands
 * keeps a record of bounded size.
 */
public final class DumHeapExhaustions {

    /** The most documents a run record names. */
    public static final int MAX_NAMED = 10;

    private final String noun;
    private final List<String> named = new ArrayList<>();
    private int count;

    /** @param noun what a document is called in the note, such as {@code item} or {@code file} */
    public DumHeapExhaustions(String noun) {
        this.noun = noun;
    }

    /** One document indexed without its text. */
    public synchronized void add(String document) {
        count++;
        if (named.size() < MAX_NAMED) {
            named.add(document);
        }
    }

    /** The run record's line, or nothing when no document ran out of heap. */
    public synchronized Optional<String> note() {
        if (count == 0) {
            return Optional.empty();
        }
        String more = count > named.size() ? " and %d more".formatted(count - named.size()) : "";
        return Optional.of("%d %s(s) ran out of memory reading their text and were indexed without it: %s%s;"
                .formatted(count, noun, String.join(", ", named), more) + " raise the heap or lower the OCR DPI");
    }
}
