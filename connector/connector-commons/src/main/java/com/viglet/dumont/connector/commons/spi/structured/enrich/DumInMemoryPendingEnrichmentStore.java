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
import java.util.concurrent.ConcurrentHashMap;

/**
 * A {@link DumPendingEnrichmentStore} in memory (roadmap <strong>D358</strong>): safe for concurrent
 * use, and forgotten by a restart, after which the next run calls each waiting enricher again.
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
public final class DumInMemoryPendingEnrichmentStore implements DumPendingEnrichmentStore {

    private record Key(String source, String recordId, String enricher) {
    }

    private final Map<Key, Entry> entries = new ConcurrentHashMap<>();

    @Override
    public Optional<Entry> find(String source, String recordId, String enricher) {
        return Optional.ofNullable(entries.get(new Key(source, recordId, enricher)));
    }

    @Override
    public Optional<Wait> byCorrelation(String correlationId) {
        return entries.entrySet().stream()
                .filter(entry -> entry.getValue().correlationId().equals(correlationId)).findFirst()
                .map(entry -> new Wait(entry.getKey().source(), entry.getKey().recordId(),
                        entry.getKey().enricher(), entry.getValue(), false));
    }

    @Override
    public void pending(String source, String recordId, String enricher, String correlationId, Instant since) {
        entries.put(new Key(source, recordId, enricher), new Entry(correlationId, since, null));
    }

    @Override
    public boolean answer(String source, String recordId, String enricher, String correlationId,
            Map<String, Object> contributions) {
        Entry[] stored = new Entry[1];
        entries.computeIfPresent(new Key(source, recordId, enricher), (key, entry) -> {
            if (!entry.correlationId().equals(correlationId)) {
                return entry;
            }
            stored[0] = new Entry(entry.correlationId(), entry.since(),
                    Map.copyOf(contributions == null ? Map.of() : contributions));
            return stored[0];
        });
        return stored[0] != null;
    }

    @Override
    public void remove(String source, String recordId, String enricher) {
        entries.remove(new Key(source, recordId, enricher));
    }

    @Override
    public void removeRecord(String source, String recordId) {
        entries.keySet().removeIf(key -> key.source().equals(source) && key.recordId().equals(recordId));
    }
}
