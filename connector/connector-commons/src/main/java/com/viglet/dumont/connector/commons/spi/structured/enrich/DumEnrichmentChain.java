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

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import com.viglet.dumont.connector.commons.spi.structured.DumStructuredRecord;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSource;
import com.viglet.dumont.connector.commons.spi.structured.provenance.DumFieldProvenance;

import lombok.extern.slf4j.Slf4j;

/**
 * An ordered list of {@link DumEnricher}s applied to a record between extraction and publish
 * (roadmap <strong>D04</strong>).
 *
 * <p>
 * Each enricher's contributions are merged back into the record by rebuilding it through the
 * schema-bound {@link DumStructuredRecord.Builder}. That single design choice gives the chain its
 * two guarantees:
 *
 * <ul>
 * <li><strong>Grounding-safe by construction.</strong> A contribution flows through
 * {@link DumStructuredRecord.Builder#set(String, Object)}, so it must target a declared field, must
 * satisfy that field's type, and a blank/empty contribution is dropped. An enricher cannot inject an
 * undeclared field, publish an empty value, or erase a value the source already supplied (the source
 * value is set first, and a blank override is grounded away). Existing values win unless an enricher
 * supplies a non-blank replacement.</li>
 * <li><strong>Never a single point of failure.</strong> An enricher that throws, or that produces an
 * invalid contribution, is logged and skipped — the record continues down the chain unchanged rather
 * than failing the whole run. A flaky LLM enricher degrades to "no classified field", not "no
 * document".</li>
 * </ul>
 *
 * <p>
 * <strong>Concurrency and time (roadmap D370).</strong> The structured loop applies the chain on its
 * extraction workers, so {@link #apply} runs for several records at once. With a timeout, each
 * enricher call is bounded: one that overruns is cancelled, its contributions for that record are
 * dropped, and it is counted for the source until {@link #takeTimeouts} reads the count into the
 * run record.
 *
 * <p>
 * <strong>Waiting (roadmap D358).</strong> With a {@link DumPendingEnrichmentStore}
 * ({@link #withPendingStore}), an enricher may answer {@link DumPending}: the chain records the
 * wait, marks the record pending and goes on with the next enricher. While the wait is open the
 * enricher is not called again for that record; once {@link #answer} stored the contributions, the
 * next pass over the record merges them instead of calling it, and forgets the wait. Given a limit,
 * a wait older than it is given up: the record goes on without that enricher's contributions and
 * the expiry is counted ({@link #takeExpired}). Without one the record is held until the answer.
 *
 * <p>
 * The chain's enrichers are fixed; build one per plugin and reuse it across records and runs. Its
 * only mutable state is the timeout and pending counts, kept per source, and the store it was given.
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
@Slf4j
public final class DumEnrichmentChain {

    private static final DumEnrichmentChain EMPTY = new DumEnrichmentChain(List.of());

    /** Where a bounded enricher call runs: one virtual thread per call, so no pool to size. */
    private static final ExecutorService BOUNDED = Executors.newVirtualThreadPerTaskExecutor();

    private final List<DumEnricher> enrichers;
    private final DumPendingEnrichmentStore pendingStore;
    private final Map<String, AtomicInteger> timeouts = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> pendings = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> expired = new ConcurrentHashMap<>();

    private DumEnrichmentChain(List<DumEnricher> enrichers) {
        this(enrichers, null);
    }

    private DumEnrichmentChain(List<DumEnricher> enrichers, DumPendingEnrichmentStore pendingStore) {
        this.enrichers = List.copyOf(enrichers);
        this.pendingStore = pendingStore;
    }

    /**
     * This chain's enrichers, able to wait on an asynchronous one (roadmap D358) through
     * {@code store}.
     */
    public DumEnrichmentChain withPendingStore(DumPendingEnrichmentStore store) {
        return new DumEnrichmentChain(enrichers, store);
    }

    /** Whether this chain can wait on an asynchronous enricher: it was given a store. */
    public boolean hasPendingStore() {
        return pendingStore != null;
    }

    /**
     * The wait {@code enricher} has open on {@code recordId}, if any (roadmap D358): what an answer
     * arriving for it is checked against before it is stored.
     */
    public Optional<DumPendingEnrichmentStore.Entry> waiting(DumStructuredSource source, String recordId,
            String enricher) {
        return pendingStore == null ? Optional.empty()
                : pendingStore.find(source.getSourceName(), recordId, enricher);
    }

    /** A chain that does nothing — the default when a plugin declares no enrichment. */
    public static DumEnrichmentChain empty() {
        return EMPTY;
    }

    public static DumEnrichmentChain of(DumEnricher... enrichers) {
        return new DumEnrichmentChain(List.of(enrichers));
    }

    public static DumEnrichmentChain of(List<DumEnricher> enrichers) {
        return enrichers == null || enrichers.isEmpty() ? EMPTY : new DumEnrichmentChain(enrichers);
    }

    public boolean isEmpty() {
        return enrichers.isEmpty();
    }

    /** The enrichers in this chain, in order — immutable. Lets a caller compose chains. */
    public List<DumEnricher> enrichers() {
        return enrichers;
    }

    /**
     * Run every applicable enricher in order, returning the enriched record. The input record is
     * never mutated; a new record is returned only when an enricher actually contributes. When the
     * chain is empty the input is returned as-is.
     */
    public DumStructuredRecord apply(DumStructuredSource source, DumStructuredRecord rec) {
        return apply(source, rec, 0L);
    }

    /**
     * As {@link #apply(DumStructuredSource, DumStructuredRecord)}, bounding each enricher call by
     * {@code timeoutMs} (roadmap D370); {@code <= 0} leaves it unbounded. An enricher that overruns
     * leaves the record as it was before that enricher, and the chain goes on with the next one.
     */
    public DumStructuredRecord apply(DumStructuredSource source, DumStructuredRecord rec, long timeoutMs) {
        return apply(source, rec, timeoutMs, null, true);
    }

    /**
     * As {@link #apply(DumStructuredSource, DumStructuredRecord, long)}, giving up any wait older
     * than {@code pendingLimit} (roadmap D358); {@code null} holds the record until the answer.
     */
    public DumStructuredRecord apply(DumStructuredSource source, DumStructuredRecord rec, long timeoutMs,
            Duration pendingLimit) {
        return apply(source, rec, timeoutMs, pendingLimit, true);
    }

    /**
     * The chain as a dry run sees it (roadmap D358): a stored answer is merged and an open wait
     * marks the record pending, but nothing is written to the store and nothing is counted.
     */
    public DumStructuredRecord preview(DumStructuredSource source, DumStructuredRecord rec) {
        return apply(source, rec, 0L, null, false);
    }

    private DumStructuredRecord apply(DumStructuredSource source, DumStructuredRecord rec, long timeoutMs,
            Duration pendingLimit, boolean writes) {
        DumStructuredRecord current = rec;
        for (DumEnricher enricher : enrichers) {
            current = applyOne(enricher, source, current, timeoutMs, pendingLimit, writes);
        }
        return current;
    }

    /**
     * How many waits on {@code source} were given up for passing their limit since the last read,
     * and resets the count (roadmap D358).
     */
    public int takeExpired(DumStructuredSource source) {
        AtomicInteger count = expired.remove(source.getSourceName());
        return count == null ? 0 : count.get();
    }

    /**
     * Stores what an asynchronous enricher's service answered for {@code recordId} (roadmap D358).
     * Returns {@code false} when nothing waits under that correlation id, as for a record deleted
     * since, or when this chain has no store.
     */
    public boolean answer(DumStructuredSource source, String recordId, String enricher, String correlationId,
            Map<String, Object> contributions) {
        return pendingStore != null && pendingStore.answer(source.getSourceName(), recordId, enricher,
                correlationId, contributions);
    }

    /**
     * How many records of {@code source} the chain left waiting since the last read, and resets the
     * count (roadmap D358).
     */
    public int takePending(DumStructuredSource source) {
        AtomicInteger count = pendings.remove(source.getSourceName());
        return count == null ? 0 : count.get();
    }

    /**
     * How many enricher calls on {@code source} overran their timeout since the last read, and
     * resets the count (roadmap D370).
     */
    public int takeTimeouts(DumStructuredSource source) {
        AtomicInteger count = timeouts.remove(source.getSourceName());
        return count == null ? 0 : count.get();
    }

    /**
     * Ends a run for every applicable enricher (roadmap D100) and returns their notes, in chain
     * order. An enricher whose hook throws is logged and skipped: a summary is never a reason to
     * fail the run it summarizes.
     */
    public List<String> runEnd(DumStructuredSource source) {
        List<String> notes = new ArrayList<>();
        for (DumEnricher enricher : enrichers) {
            if (!enricher.appliesTo(source)) {
                continue;
            }
            try {
                List<String> enricherNotes = enricher.onRunEnd(source);
                if (enricherNotes != null) {
                    enricherNotes.stream().filter(note -> note != null && !note.isBlank())
                            .forEach(notes::add);
                }
            } catch (RuntimeException e) {
                log.warn("Enricher '{}' failed to end its run for source '{}': {}", enricher.name(),
                        source.getSourceName(), e.getMessage());
            }
        }
        return notes;
    }

    /**
     * Tells every applicable enricher that {@code documentId} of {@code source} left the index
     * (roadmap D113). An enricher whose hook throws is logged and skipped.
     */
    public void deindexed(DumStructuredSource source, String documentId) {
        if (pendingStore != null) {
            // D358: an answer that arrives for a record gone since is dropped, not merged.
            pendingStore.removeRecord(source.getSourceName(), documentId);
        }
        for (DumEnricher enricher : enrichers) {
            if (!enricher.appliesTo(source)) {
                continue;
            }
            try {
                enricher.onDeindexed(source, documentId);
            } catch (RuntimeException e) {
                log.warn("Enricher '{}' failed on deindexed '{}' of source '{}': {}", enricher.name(),
                        documentId, source.getSourceName(), e.getMessage());
            }
        }
    }

    /**
     * Whether a contribution only repeats the value the record already holds (D101). Such a
     * pass-through keeps the field's existing provenance instead of being re-tagged to the
     * enricher, since the enricher did not produce it.
     */
    private static boolean passesThrough(DumStructuredRecord rec, String field, Object contributed) {
        Object current = rec.values().get(field);
        if (current == null || contributed == null) {
            return false;
        }
        if (current.equals(contributed)) {
            return true;
        }
        return current instanceof List<?> list && list.size() == 1 && list.getFirst().equals(contributed);
    }

    private DumStructuredRecord applyOne(DumEnricher enricher, DumStructuredSource source,
            DumStructuredRecord rec, long timeoutMs, Duration pendingLimit, boolean writes) {
        if (!enricher.appliesTo(source)) {
            return rec;
        }
        Optional<DumPendingEnrichmentStore.Entry> waiting = pendingStore == null ? Optional.empty()
                : pendingStore.find(source.getSourceName(), rec.id(), enricher.name());
        if (waiting.isPresent()) {
            return resume(enricher, source, rec, waiting.get(), pendingLimit, writes);
        }
        Map<String, Object> contributions;
        try {
            contributions = timeoutMs > 0 ? bounded(enricher, source, rec, timeoutMs)
                    : enricher.enrich(source, rec);
        } catch (EnricherTimeout e) {
            timeouts.computeIfAbsent(source.getSourceName(), name -> new AtomicInteger()).incrementAndGet();
            log.warn("Enricher '{}' took longer than {} ms on record '{}' in source '{}' - its contributions"
                    + " were dropped", enricher.name(), timeoutMs, rec.id(), source.getSourceName());
            return rec;
        } catch (RuntimeException e) {
            log.warn("Enricher '{}' failed on record '{}' in source '{}' — record left unchanged",
                    enricher.name(), rec.id(), source.getSourceName(), e);
            return rec;
        }
        if (contributions == null || contributions.isEmpty()) {
            return rec;
        }
        DumPending pending = DumPending.in(contributions);
        if (pending != null) {
            if (pendingStore == null) {
                log.warn("Enricher '{}' answered pending on record '{}' in source '{}', but this chain has no"
                        + " store to wait in - record left unchanged", enricher.name(), rec.id(),
                        source.getSourceName());
                return rec;
            }
            if (writes) {
                pendingStore.pending(source.getSourceName(), rec.id(), enricher.name(), pending.correlationId(),
                        Instant.now());
            }
            return markPending(source, rec, pending.correlationId(), writes);
        }
        return merge(enricher, rec, contributions);
    }

    /** A record whose enricher already has a wait on file: still waiting, or answered. */
    private DumStructuredRecord resume(DumEnricher enricher, DumStructuredSource source, DumStructuredRecord rec,
            DumPendingEnrichmentStore.Entry entry, Duration pendingLimit, boolean writes) {
        if (!entry.answered()) {
            if (pendingLimit != null && entry.since().plus(pendingLimit).isBefore(Instant.now())) {
                // Waited past the source's limit: go on without this enricher, and say so.
                if (writes) {
                    pendingStore.remove(source.getSourceName(), rec.id(), enricher.name());
                    expired.computeIfAbsent(source.getSourceName(), name -> new AtomicInteger()).incrementAndGet();
                }
                log.warn("Enricher '{}' gave no answer for record '{}' in source '{}' within {} - published"
                        + " without it", enricher.name(), rec.id(), source.getSourceName(), pendingLimit);
                return rec;
            }
            return markPending(source, rec, entry.correlationId(), writes);
        }
        if (writes) {
            pendingStore.remove(source.getSourceName(), rec.id(), enricher.name());
        }
        return entry.answer().isEmpty() ? rec : merge(enricher, rec, entry.answer());
    }

    private DumStructuredRecord markPending(DumStructuredSource source, DumStructuredRecord rec,
            String correlationId, boolean writes) {
        if (writes && !DumPending.isPending(rec)) {
            pendings.computeIfAbsent(source.getSourceName(), name -> new AtomicInteger()).incrementAndGet();
        }
        return rec.toBuilder().transientValue(DumPending.KEY, correlationId).build();
    }

    /** One enricher call bounded by {@code timeoutMs}; an overrun is cancelled and thrown as a timeout. */
    private static Map<String, Object> bounded(DumEnricher enricher, DumStructuredSource source,
            DumStructuredRecord rec, long timeoutMs) {
        Future<Map<String, Object>> call = BOUNDED.submit(() -> enricher.enrich(source, rec));
        try {
            return call.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            call.cancel(true);
            throw new EnricherTimeout();
        } catch (InterruptedException e) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while enriching", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            throw cause instanceof RuntimeException runtime ? runtime : new IllegalStateException(cause);
        }
    }

    /** An enricher call that overran its timeout (D370). */
    private static final class EnricherTimeout extends RuntimeException {
        private static final long serialVersionUID = 1L;

        EnricherTimeout() {
            super(null, null, false, false);
        }
    }

    private DumStructuredRecord merge(DumEnricher enricher, DumStructuredRecord rec,
            Map<String, Object> contributions) {
        try {
            // Source values first, each keeping its origin (D16), and the record's transients (D97);
            // a non-blank contribution then overrides — and re-tags the field's provenance to this
            // enricher — while a blank one is dropped (the source value and its provenance survive).
            DumStructuredRecord.Builder builder = rec.toBuilder();
            DumFieldProvenance enriched = DumFieldProvenance.enrichment(enricher.name());
            contributions.forEach((field, value) -> {
                // D102: an invalid contribution drops that field alone. The builder validates before
                // it writes, so a refused contribution leaves the rest of the record as it was.
                try {
                    mergeOne(builder, rec, enriched, field, value);
                } catch (RuntimeException e) {
                    log.warn("Enricher '{}' contribution to '{}' on record '{}' dropped: {}",
                            enricher.name(), field, rec.id(), e.getMessage());
                }
            });
            return builder.build();
        } catch (RuntimeException e) {
            log.warn("Enricher '{}' could not be merged into record '{}', record left unchanged: {}",
                    enricher.name(), rec.id(), e.getMessage());
            return rec;
        }
    }

    private static void mergeOne(DumStructuredRecord.Builder builder, DumStructuredRecord rec,
            DumFieldProvenance enriched, String field, Object value) {
        if (value instanceof DumTransient working) {
            builder.transientValue(field, working.value());
        } else if (value == DumClear.FIELD) {
            // D98: an explicit clear removes the source's value; a blank one never does.
            builder.clear(field);
        } else if (value instanceof DumSourced sourced) {
            // D101: the enricher names where it read the value, and how sure it is.
            if (!passesThrough(rec, field, sourced.value())) {
                builder.set(field, sourced.value(), new DumFieldProvenance(enriched.strategy(),
                        sourced.selector(), sourced.confidence(), null));
            }
        } else if (!passesThrough(rec, field, value)) {
            builder.set(field, value, enriched);
        }
    }
}
