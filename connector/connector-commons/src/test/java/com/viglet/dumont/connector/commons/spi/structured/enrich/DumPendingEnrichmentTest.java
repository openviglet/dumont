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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.viglet.dumont.connector.commons.DumConnectorContext;
import com.viglet.dumont.connector.commons.DumConnectorSession;
import com.viglet.dumont.connector.commons.domain.DumConnectorIndexing;
import com.viglet.dumont.connector.commons.domain.DumJobItemWithSession;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredRecord;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSchema;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSource;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSourcePlugin;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSourceProvider;
import com.viglet.dumont.connector.commons.spi.structured.preview.DumPreviewSnapshot;
import com.viglet.dumont.connector.commons.spi.structured.preview.DumStructuredPreview;
import com.viglet.dumont.connector.commons.spi.structured.preview.DumStructuredPreviewer;

/** An enricher that finishes later holds its record back until its service answers (roadmap D358). */
class DumPendingEnrichmentTest {

    private static final DumStructuredSchema SCHEMA = DumStructuredSchema.builder()
            .string("title").string("label").build();

    private final DumInMemoryPendingEnrichmentStore store = new DumInMemoryPendingEnrichmentStore();
    private final Classifier classifier = new Classifier();
    private final CapturingContext context = new CapturingContext();
    private final List<DumStructuredRecord> records = new ArrayList<>(
            List.of(rec("1", "Report"), rec("2", "Memo")));
    private final Plugin plugin = new Plugin(context,
            DumEnrichmentChain.of(classifier).withPendingStore(store), source(records));

    @Test
    void aPendingRecordIsHeldBackKeptAliveAndNoted() {
        plugin.indexAll("docs");

        assertTrue(context.items.isEmpty(), "nothing is published while its enricher works");
        assertEquals(List.of("1", "2"), context.keptAlive, "what they published before survives the sweep");
        assertEquals(List.of("2 record(s) wait for an asynchronous enricher and are published when it answers"),
                context.notes);
        assertEquals(2, classifier.calls.get());
    }

    @Test
    void aRunWhileARecordWaitsReusesItsCorrelationIdInsteadOfSubmittingAgain() {
        plugin.indexAll("docs");
        plugin.indexAll("docs");

        assertEquals(2, classifier.calls.get(), "the second run did not call the enricher again");
        assertEquals("job-1", store.find("docs", "1", "classifier").orElseThrow().correlationId());
        assertTrue(context.items.isEmpty());
    }

    @Test
    void theAnswerIsMergedThroughTheSchemaAndPublished() {
        plugin.indexAll("docs");

        assertTrue(plugin.completeEnrichment("docs", "1", "classifier", "job-1",
                Map.of("label", "finance")));

        assertEquals(1, context.items.size(), "the answered record is published");
        assertTrue(store.find("docs", "1", "classifier").isEmpty(), "the wait is closed");
        assertEquals(2, classifier.calls.get(), "the answer replaced a call, it did not add one");

        // The record's next pass calls the enricher again, as for any record.
        plugin.indexById("docs", List.of("1"));
        assertEquals(3, classifier.calls.get());
    }

    @Test
    void anAnswerForARecordDeletedSinceIsDropped() {
        plugin.indexAll("docs");
        DumEnrichmentChain.of(classifier).withPendingStore(store).deindexed(source(records), "1");

        assertFalse(plugin.completeEnrichment("docs", "1", "classifier", "job-1", Map.of("label", "x")));
        assertTrue(context.items.isEmpty());
    }

    @Test
    void anAnswerUnderAnotherCorrelationIdIsDropped() {
        plugin.indexAll("docs");

        assertFalse(plugin.completeEnrichment("docs", "1", "classifier", "job-9", Map.of("label", "x")));
        assertFalse(store.find("docs", "1", "classifier").orElseThrow().answered());
    }

    @Test
    void aWaitPastTheSourcesLimitIsGivenUpAndTheRecordPublishedWithoutIt() {
        Plugin limited = new Plugin(context, DumEnrichmentChain.of(classifier).withPendingStore(store),
                source(records), Duration.ofHours(1));
        store.pending("docs", "1", "classifier", "job-1", Instant.now().minus(Duration.ofHours(2)));
        store.pending("docs", "2", "classifier", "job-2", Instant.now());

        limited.indexAll("docs");

        assertEquals(1, context.items.size(), "the expired record is published, the fresh one still waits");
        assertEquals(List.of("2"), context.keptAlive);
        assertTrue(store.find("docs", "1", "classifier").isEmpty(), "the expired wait is forgotten");
        assertEquals(0, classifier.calls.get(), "neither record called the enricher again this run");
        assertEquals(List.of(
                "1 record(s) wait for an asynchronous enricher and are published when it answers",
                "1 record(s) published without an asynchronous enricher that gave no answer within PT1H"),
                context.notes);
    }

    @Test
    void anAnswerNamingAFieldTheSchemaDoesNotDeclareIsRefusedWhole() {
        plugin.indexAll("docs");

        DumEnrichmentAnswer answer = plugin.answerEnrichment("docs", "1", "classifier", "job-1",
                Map.of("label", "finance", "ghost", "x", "aura", "y"));

        assertEquals(DumEnrichmentAnswer.Status.UNDECLARED, answer.status());
        assertEquals(List.of("aura", "ghost"), answer.undeclared());
        assertFalse(store.find("docs", "1", "classifier").orElseThrow().answered(), "nothing was stored");
    }

    @Test
    void anAnswerArrivingAfterTheLimitIsDroppedBeforeAnyRunGaveTheWaitUp() {
        Plugin limited = new Plugin(context, DumEnrichmentChain.of(classifier).withPendingStore(store),
                source(records), Duration.ofHours(1));
        store.pending("docs", "1", "classifier", "job-1", Instant.now().minus(Duration.ofHours(2)));

        assertEquals(DumEnrichmentAnswer.Status.GONE, limited.answerEnrichment("docs", "1", "classifier",
                "job-1", Map.of("label", "late")).status());
        assertFalse(store.find("docs", "1", "classifier").orElseThrow().answered(),
                "the next run publishes the record without it");
    }

    @Test
    void anAcceptedAnswerIsStoredWithoutReindexing() {
        plugin.indexAll("docs");

        assertEquals(DumEnrichmentAnswer.Status.ACCEPTED, plugin.answerEnrichment("docs", "1", "classifier",
                "job-1", Map.of("label", "finance")).status());
        assertTrue(store.find("docs", "1", "classifier").orElseThrow().answered());
        assertTrue(context.items.isEmpty(), "the caller re-indexes, on its own thread");
    }

    @Test
    void aWaitIsFoundByItsCorrelationIdAlone() {
        store.pending("docs", "1", "classifier", "job-1", Instant.now());

        DumPendingEnrichmentStore.Wait wait = store.byCorrelation("job-1").orElseThrow();

        assertEquals("docs", wait.source());
        assertEquals("1", wait.recordId());
        assertEquals("classifier", wait.enricher());
        assertFalse(wait.closed());
        assertTrue(store.byCorrelation("job-9").isEmpty());
    }

    @Test
    void aChainWithoutAStoreWaitsInTheContextsAndTakesItsLimit() {
        DumInMemoryPendingEnrichmentStore contextStore = new DumInMemoryPendingEnrichmentStore();
        CapturingContext storing = new CapturingContext() {
            @Override
            public DumPendingEnrichmentStore pendingEnrichmentStore() {
                return contextStore;
            }

            @Override
            public Duration pendingEnrichmentLimit() {
                return Duration.ofHours(1);
            }
        };
        DefaultLimitPlugin wired = new DefaultLimitPlugin(storing, DumEnrichmentChain.of(classifier),
                source(records));
        contextStore.pending("docs", "1", "classifier", "job-1", Instant.now().minus(Duration.ofHours(2)));

        wired.indexAll("docs");

        assertTrue(contextStore.find("docs", "2", "classifier").isPresent(), "the new wait is in the context's");
        assertTrue(contextStore.find("docs", "1", "classifier").isEmpty(), "the context's limit gave the old up");
        assertEquals(1, storing.items.size());
    }

    @Test
    void withoutALimitAnOldWaitIsStillHeld() {
        store.pending("docs", "1", "classifier", "job-1", Instant.now().minus(Duration.ofDays(30)));

        plugin.indexAll("docs");

        assertTrue(store.find("docs", "1", "classifier").isPresent());
        assertTrue(context.keptAlive.contains("1"));
    }

    @Test
    void thePreviewShowsTheRecordPendingAndWritesNothing() {
        DumEnrichmentChain chain = DumEnrichmentChain.of(classifier).withPendingStore(store);

        DumStructuredRecord previewed = chain.preview(source(records), rec("1", "Report"));

        assertTrue(DumPending.isPending(previewed));
        assertTrue(store.find("docs", "1", "classifier").isEmpty(), "a preview opens no wait");
        assertEquals(0, chain.takePending(source(records)));
    }

    @Test
    void thePreviewSamplesAPendingRecordAsHeldBackNotAsSkipped() {
        DumEnrichmentChain chain = DumEnrichmentChain.of(classifier).withPendingStore(store);

        DumStructuredPreview preview = DumStructuredPreviewer.preview(source(records), 5, chain,
                DumPreviewSnapshot.empty());

        DumStructuredPreview.SampleRecord sample = preview.samples().getFirst();
        assertTrue(sample.pending());
        assertFalse(sample.wouldIndex());
        assertTrue(preview.skipped().isEmpty(), "a pending record misses no mandatory field");
        assertEquals(0, preview.documentDiff().added(), "nor is it counted as a document to add");
    }

    @Test
    void withoutAStoreAPendingAnswerContributesNothing() {
        DumStructuredRecord out = DumEnrichmentChain.of(classifier).apply(source(records), rec("1", "Report"));

        assertFalse(DumPending.isPending(out), "a chain that cannot wait publishes the record as it is");
        assertFalse(out.has("label"));
    }

    // --- helpers -------------------------------------------------------------------------------

    /** Submits every record to a slow service and answers with its job id. */
    private static final class Classifier implements DumEnricher {
        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public String name() {
            return "classifier";
        }

        @Override
        public Map<String, Object> enrich(DumStructuredSource source, DumStructuredRecord rec) {
            calls.incrementAndGet();
            return DumPending.answer("job-" + rec.id());
        }
    }

    private static DumStructuredRecord rec(String id, String title) {
        return DumStructuredRecord.builder(id, SCHEMA).set("title", title).build();
    }

    private static DumStructuredSource source(List<DumStructuredRecord> records) {
        return new DumStructuredSource() {
            @Override
            public String getSourceName() {
                return "docs";
            }

            @Override
            public String getProviderName() {
                return "TEST";
            }

            @Override
            public Collection<String> getSiteNames() {
                return List.of();
            }

            @Override
            public DumStructuredSchema schema() {
                return SCHEMA;
            }

            @Override
            public List<String> discover() {
                return records.stream().map(DumStructuredRecord::id).toList();
            }

            @Override
            public Optional<DumStructuredRecord> extract(String contentId) {
                return records.stream().filter(r -> r.id().equals(contentId)).findFirst();
            }
        };
    }

    /** A plugin that leaves {@code pendingLimit} to the base class, which asks the context. */
    private static final class DefaultLimitPlugin extends DumStructuredSourcePlugin {
        private final DumStructuredSource source;

        DefaultLimitPlugin(DumConnectorContext context, DumEnrichmentChain chain, DumStructuredSource source) {
            super(context, chain);
            this.source = source;
        }

        @Override
        protected DumStructuredSourceProvider provider() {
            return new DumStructuredSourceProvider() {
                @Override
                public String getProviderName() {
                    return "TEST";
                }

                @Override
                public Collection<String> sourceNames() {
                    return List.of("docs");
                }

                @Override
                public Optional<DumStructuredSource> resolve(String sourceName) {
                    return Optional.of(source);
                }
            };
        }
    }

    private static final class Plugin extends DumStructuredSourcePlugin {
        private final DumStructuredSource source;
        private final Duration pendingLimit;

        Plugin(DumConnectorContext context, DumEnrichmentChain chain, DumStructuredSource source) {
            this(context, chain, source, null);
        }

        Plugin(DumConnectorContext context, DumEnrichmentChain chain, DumStructuredSource source,
                Duration pendingLimit) {
            super(context, chain);
            this.source = source;
            this.pendingLimit = pendingLimit;
        }

        @Override
        protected Duration pendingLimit(DumStructuredSource structuredSource) {
            return pendingLimit;
        }

        @Override
        protected DumStructuredSourceProvider provider() {
            return new DumStructuredSourceProvider() {
                @Override
                public String getProviderName() {
                    return "TEST";
                }

                @Override
                public Collection<String> sourceNames() {
                    return List.of("docs");
                }

                @Override
                public Optional<DumStructuredSource> resolve(String sourceName) {
                    return Optional.of(source);
                }
            };
        }
    }

    private static class CapturingContext implements DumConnectorContext {
        private final List<DumJobItemWithSession> items = new ArrayList<>();
        private List<String> keptAlive = List.of();
        private List<String> notes;

        @Override
        public int keepAlive(DumConnectorSession session, Collection<String> objectIds) {
            keptAlive = List.copyOf(objectIds);
            return objectIds.size();
        }

        @Override
        public void recordRunOutcome(DumConnectorSession session, boolean partial, List<String> notes) {
            this.notes = List.copyOf(notes);
        }

        @Override
        public boolean addJobItem(DumJobItemWithSession item) {
            return items.add(item);
        }

        @Override
        public void finishIndexing(DumConnectorSession session, boolean standalone) {
            // nothing to finish
        }

        @Override
        public List<DumConnectorIndexing> getIndexingItem(String objectId, String source, String provider) {
            return List.of();
        }

        @Override
        public List<String> getObjectIdByDependency(String source, String provider,
                List<String> dependenciesObjectIdList) {
            return List.of();
        }
    }
}
