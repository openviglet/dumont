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

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * Where the asynchronous enrichments a record waits on are kept between the call that started them
 * and the answer that ends them (roadmap <strong>D358</strong>). One entry per source, record id
 * and enricher name. Implementations must be safe for concurrent use: the chain runs on the
 * extraction workers (D370).
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
public interface DumPendingEnrichmentStore {

    /**
     * One wait: the correlation id the enricher's service answers under, since when, and the
     * contributions once they arrived ({@code null} while still waiting).
     */
    record Entry(String correlationId, Instant since, Map<String, Object> answer) {

        public boolean answered() {
            return answer != null;
        }
    }

    /**
     * One wait looked up by its correlation id (roadmap D358): whose record it is, and whether it was
     * already closed, by an answer merged, a limit passed or the record leaving the index. A store
     * that forgets closed waits never reports one closed: it reports nothing.
     */
    record Wait(String source, String recordId, String enricher, Entry entry, boolean closed) {
    }

    Optional<Entry> find(String source, String recordId, String enricher);

    /**
     * The wait recorded under {@code correlationId}, open or closed, for an answer that arrives
     * over the network and names nothing else (roadmap D358). Empty by default: a store that cannot
     * look a wait up by its id cannot be answered that way.
     */
    default Optional<Wait> byCorrelation(String correlationId) {
        return Optional.empty();
    }

    /** Records that {@code enricher} started work on {@code recordId}, under {@code correlationId}. */
    void pending(String source, String recordId, String enricher, String correlationId, Instant since);

    /**
     * Stores the contributions the service answered with. Returns {@code false}, storing nothing,
     * when no wait is recorded under that correlation id, as for a record deleted since.
     */
    boolean answer(String source, String recordId, String enricher, String correlationId,
            Map<String, Object> contributions);

    /** Forgets one wait, answered or not. */
    void remove(String source, String recordId, String enricher);

    /** Forgets every wait of {@code recordId}, which left the index. */
    void removeRecord(String source, String recordId);
}
