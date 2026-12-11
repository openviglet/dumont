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
package com.viglet.dumont.connector.enrich;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.viglet.dumont.connector.commons.spi.structured.enrich.DumPendingEnrichmentStore;
import com.viglet.dumont.connector.persistence.model.DumPendingEnrichmentModel;
import com.viglet.dumont.connector.persistence.repository.DumPendingEnrichmentRepository;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The persistent {@link DumPendingEnrichmentStore} (roadmap <strong>D358</strong>): waits in
 * {@code dum_pending_enrichment}, so a record waiting on an asynchronous enricher still waits after
 * a restart, and its service can answer over REST by correlation id. The connector context hands it
 * to every structured plugin whose chain has no store of its own.
 *
 * <p>
 * Closing a wait keeps its row, stamped {@code closed_at}, for {@link #TOMBSTONE_RETENTION}: an
 * answer arriving after that is told the wait is gone rather than that its id is unknown.
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
@Slf4j
@Component
public class DumJpaPendingEnrichmentStore implements DumPendingEnrichmentStore {

    /** How long a closed wait is remembered. */
    static final Duration TOMBSTONE_RETENTION = Duration.ofDays(30);

    private static final TypeReference<Map<String, Object>> ANSWER = new TypeReference<>() {
    };

    private final DumPendingEnrichmentRepository waits;
    private final JsonMapper json = JsonMapper.builder().build();

    public DumJpaPendingEnrichmentStore(DumPendingEnrichmentRepository waits) {
        this.waits = waits;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Entry> find(String source, String recordId, String enricher) {
        return open(source, recordId, enricher).map(this::entry);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Wait> byCorrelation(String correlationId) {
        return waits.findFirstByCorrelationIdOrderByIdDesc(correlationId)
                .map(row -> new Wait(row.getSource(), row.getRecordId(), row.getEnricher(), entry(row),
                        row.getClosedAt() != null));
    }

    @Override
    @Transactional
    public void pending(String source, String recordId, String enricher, String correlationId, Instant since) {
        DumPendingEnrichmentModel row = waits
                .findFirstBySourceAndRecordIdAndEnricherOrderByIdDesc(source, recordId, enricher)
                .orElseGet(() -> DumPendingEnrichmentModel.builder().source(source).recordId(recordId)
                        .enricher(enricher).build());
        row.setCorrelationId(correlationId);
        row.setSince(since);
        row.setAnswerJson(null);
        row.setClosedAt(null);
        waits.save(row);
    }

    @Override
    @Transactional
    public boolean answer(String source, String recordId, String enricher, String correlationId,
            Map<String, Object> contributions) {
        Optional<DumPendingEnrichmentModel> row = open(source, recordId, enricher)
                .filter(open -> open.getCorrelationId().equals(correlationId));
        row.ifPresent(open -> {
            open.setAnswerJson(json.writeValueAsString(contributions == null ? Map.of() : contributions));
            waits.save(open);
        });
        return row.isPresent();
    }

    @Override
    @Transactional
    public void remove(String source, String recordId, String enricher) {
        open(source, recordId, enricher).ifPresent(this::close);
    }

    @Override
    @Transactional
    public void removeRecord(String source, String recordId) {
        waits.findBySourceAndRecordIdAndClosedAtIsNull(source, recordId).forEach(this::close);
    }

    /** Forgets the waits closed longer ago than {@link #TOMBSTONE_RETENTION}. */
    @Scheduled(fixedDelayString = "PT6H", initialDelayString = "PT10M")
    @Transactional
    public void purgeClosed() {
        long purged = waits.deleteByClosedAtBefore(Instant.now().minus(TOMBSTONE_RETENTION));
        if (purged > 0) {
            log.info("Forgot {} asynchronous enrichment wait(s) closed over {} ago", purged, TOMBSTONE_RETENTION);
        }
    }

    private Optional<DumPendingEnrichmentModel> open(String source, String recordId, String enricher) {
        return waits.findFirstBySourceAndRecordIdAndEnricherOrderByIdDesc(source, recordId, enricher)
                .filter(row -> row.getClosedAt() == null);
    }

    private void close(DumPendingEnrichmentModel row) {
        row.setClosedAt(Instant.now());
        waits.save(row);
    }

    private Entry entry(DumPendingEnrichmentModel row) {
        return new Entry(row.getCorrelationId(), row.getSince(),
                row.getAnswerJson() == null ? null : json.readValue(row.getAnswerJson(), ANSWER));
    }
}
