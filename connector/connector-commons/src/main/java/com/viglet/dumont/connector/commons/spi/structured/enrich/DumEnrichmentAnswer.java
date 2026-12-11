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

package com.viglet.dumont.connector.commons.spi.structured.enrich;

import java.util.List;

/**
 * What an answer to an asynchronous enricher came to (roadmap <strong>D358</strong>), so the
 * endpoint that received it can say so to the service that sent it.
 *
 * @param status    the outcome
 * @param undeclared the contributed field names the source's schema does not declare, for
 *                  {@link Status#UNDECLARED}; empty otherwise
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
public record DumEnrichmentAnswer(Status status, List<String> undeclared) {

    public enum Status {
        /** Stored: the record is re-indexed with the contributions merged. */
        ACCEPTED,
        /** Nothing is waiting any more: the limit passed, the record or its source left. Dropped. */
        GONE,
        /** The answer names fields the source's schema does not declare. Nothing was stored. */
        UNDECLARED
    }

    public DumEnrichmentAnswer {
        undeclared = undeclared == null ? List.of() : List.copyOf(undeclared);
    }

    public static DumEnrichmentAnswer accepted() {
        return new DumEnrichmentAnswer(Status.ACCEPTED, List.of());
    }

    public static DumEnrichmentAnswer gone() {
        return new DumEnrichmentAnswer(Status.GONE, List.of());
    }

    public static DumEnrichmentAnswer undeclared(List<String> fields) {
        return new DumEnrichmentAnswer(Status.UNDECLARED, fields);
    }
}
