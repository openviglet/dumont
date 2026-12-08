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

import java.util.Map;

import com.viglet.dumont.connector.commons.spi.structured.DumStructuredRecord;

/**
 * An enricher's answer that it has started work it will finish later (roadmap <strong>D358</strong>).
 *
 * <p>
 * An enricher whose work takes minutes (page OCR, several model calls) submits it to its service and
 * returns {@link #answer(String)} with the service's correlation id instead of contributions. The
 * {@link DumEnrichmentChain}, given a {@link DumPendingEnrichmentStore}, records the wait and marks
 * the record pending; the structured loop then holds that record back from publishing and keeps the
 * document it published before alive in the sweep. While the record waits, later runs never call the
 * enricher again for it: they find the same correlation id in the store. When the service answers,
 * {@code DumStructuredSourcePlugin.completeEnrichment} stores the contributions and re-indexes the
 * record, and the chain merges them in place of a new call, through the same schema-bound builder.
 *
 * <p>
 * Without a store the chain cannot wait, so a pending answer contributes nothing and is logged.
 *
 * @param correlationId the id the enricher's service will answer under
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
public record DumPending(String correlationId) {

    /** The key a pending answer travels under, and the transient that marks a record pending. */
    public static final String KEY = "dumont.pending";

    public DumPending {
        if (correlationId == null || correlationId.isBlank()) {
            throw new IllegalArgumentException("A pending enrichment needs a correlation id");
        }
    }

    /** The whole answer of an enricher that will finish later. */
    public static Map<String, Object> answer(String correlationId) {
        return Map.of(KEY, new DumPending(correlationId));
    }

    /** The pending marker in an enricher's answer, if the answer is one. */
    static DumPending in(Map<String, Object> contributions) {
        return contributions.get(KEY) instanceof DumPending pending ? pending : null;
    }

    /** Whether the chain left {@code rec} waiting on an enricher, so it must not be published yet. */
    public static boolean isPending(DumStructuredRecord rec) {
        return rec.transients().containsKey(KEY);
    }
}
