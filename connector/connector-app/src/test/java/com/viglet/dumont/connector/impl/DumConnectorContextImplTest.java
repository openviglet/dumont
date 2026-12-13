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

package com.viglet.dumont.connector.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.viglet.dumont.connector.batch.DumQueueDiskFullException;
import com.viglet.dumont.connector.commons.plugin.DumRunStoppedException;
import com.viglet.dumont.connector.queue.DumDeliveryBreaker;
import com.viglet.dumont.connector.batch.JobItemBatchProcessor;
import com.viglet.dumont.connector.chain.JobProcessingChain;
import com.viglet.dumont.connector.commons.DumConnectorSession;
import com.viglet.dumont.commons.indexing.DumIndexingStatus;
import com.viglet.dumont.connector.commons.domain.DumIndexInventoryEntry;
import com.viglet.dumont.connector.commons.domain.DumIndexingSchema;
import com.viglet.dumont.connector.commons.domain.DumJobItemWithSession;
import com.viglet.dumont.connector.commons.plugin.DumIndexingPlugin;
import com.viglet.dumont.connector.persistence.model.DumConnectorIndexingModel;
import com.viglet.dumont.connector.service.DumConnectorIndexingService;
import com.viglet.turing.client.sn.job.TurSNJobAction;
import com.viglet.turing.client.sn.job.TurSNJobAttributeSpec;
import com.viglet.turing.client.sn.job.TurSNJobItem;

@ExtendWith(MockitoExtension.class)
class DumConnectorContextImplTest {

    @Mock
    private DumConnectorIndexingService indexingService;
    @Mock
    private JobItemBatchProcessor batchProcessor;
    @Mock
    private JobProcessingChain processingChain;
    @Mock
    private DumIndexingPlugin indexingPlugin;

    private DumConnectorContextImpl context;

    @BeforeEach
    void setUp() {
        context = context(true);
    }

    private DumConnectorContextImpl context(boolean provisionEnabled) {
        return new DumConnectorContextImpl(indexingService, batchProcessor, processingChain,
                indexingPlugin, provisionEnabled);
    }

    private static DumIndexingSchema schema() {
        return new DumIndexingSchema("Sample", Locale.US,
                List.of(new TurSNJobAttributeSpec()));
    }

    @Test
    void provisionSchemaReachesTheIndexingPlugin() {
        DumIndexingSchema schema = schema();

        context.provisionSchema(schema);

        verify(indexingPlugin).provision(schema);
    }

    @Test
    void provisionSchemaIsSkippedWhenDisabled() {
        context(false).provisionSchema(schema());

        verify(indexingPlugin, never()).provision(any());
    }

    @Test
    void provisionSchemaIsSkippedForAnEmptyOrAbsentSchema() {
        context.provisionSchema(null);
        context.provisionSchema(new DumIndexingSchema("Sample", Locale.US, List.of()));

        verify(indexingPlugin, never()).provision(any());
    }

    private static DumConnectorIndexingModel row(String objectId, DumIndexingStatus status) {
        return DumConnectorIndexingModel.builder().objectId(objectId).status(status).build();
    }

    /**
     * D343: once the backend is down, the run's next document is refused with the reason, and its
     * finish neither sweeps nor reads clean — even when the connector asked for a sweeping finish.
     */
    @Test
    void aStoppedRunRefusesItsNextDocumentAndFinishesWithoutTheSweep() {
        when(indexingPlugin.unreachable()).thenReturn(Optional.of("Viglet Turing unreachable at http://t"));
        DumDeliveryBreaker breaker = new DumDeliveryBreaker(indexingPlugin, 1);
        DumConnectorContextImpl stopping = new DumConnectorContextImpl(indexingService, batchProcessor,
                processingChain, indexingPlugin, true, breaker, null, null);
        DumConnectorSession session = new DumConnectorSession("wknd", "turing", Locale.US);
        breaker.failed("wknd");

        assertThatThrownBy(() -> stopping.addJobItem(new DumJobItemWithSession(
                new TurSNJobItem(TurSNJobAction.CREATE, List.of("Sample"), Locale.US, Map.of("id", "a")),
                session, Set.of(), false)))
                .isInstanceOf(DumRunStoppedException.class)
                .hasMessage("Viglet Turing unreachable at http://t");

        stopping.finishIndexing(session, false);

        verify(indexingService).recordRunOutcome("wknd", "turing", true,
                List.of("stopped: Viglet Turing unreachable at http://t"), List.of());
        verify(indexingService, never()).getShouldBeDeIndexedList(any());
        assertThat(breaker.stopped("wknd")).isEmpty();
    }

    /** D342: the first site the backend says cannot take the run names why. */
    @Test
    void missingSiteAsksEverySiteAndAnswersTheFirstReason() {
        when(indexingPlugin.missingSite("A", Locale.US)).thenReturn(Optional.empty());
        when(indexingPlugin.missingSite("B", Locale.US))
                .thenReturn(Optional.of("SN site 'B' not found in Viglet Turing"));

        assertThat(context.missingSite(List.of("A", "B"), Locale.US))
                .contains("SN site 'B' not found in Viglet Turing");
        assertThat(context.missingSite(null, Locale.US)).isEmpty();
    }

    /** D341: an emptied site forgets every row, so Index All sends every item again. */
    @Test
    void forgetUnindexedDropsTheRowsTheIndexLost() {
        DumConnectorIndexingModel kept = row("a", DumIndexingStatus.INDEXED);
        DumConnectorIndexingModel lost = row("b", DumIndexingStatus.PREPARE_UNCHANGED);
        DumConnectorIndexingModel repair = row("c", DumIndexingStatus.NOT_PROCESSED);
        when(indexingPlugin.inventory("Site", "src"))
                .thenReturn(Optional.of(List.of(new DumIndexInventoryEntry("a", null, null))));
        when(indexingService.getAllBySourceAndProvider("src", "CATALOG"))
                .thenReturn(List.of(kept, lost, repair));

        assertThat(context.forgetUnindexed("src", "CATALOG", List.of("Site"))).isTrue();

        verify(indexingService).deleteAll(List.of(lost));
    }

    /** D341: a site holding nothing of the source asks for everything, even with no row to forget. */
    @Test
    void anEmptySiteAsksForEverythingWithNothingToForget() {
        when(indexingPlugin.inventory("Site", "src")).thenReturn(Optional.of(List.of()));
        when(indexingService.getAllBySourceAndProvider("src", "CATALOG")).thenReturn(List.of());

        assertThat(context.forgetUnindexed("src", "CATALOG", List.of("Site"))).isTrue();

        verify(indexingService, never()).deleteAll(any());
    }

    /** D341: an index that agrees with the ledger changes nothing. */
    @Test
    void anAgreeingIndexForgetsNothing() {
        when(indexingPlugin.inventory("Site", "src"))
                .thenReturn(Optional.of(List.of(new DumIndexInventoryEntry("a", null, null))));
        when(indexingService.getAllBySourceAndProvider("src", "CATALOG"))
                .thenReturn(List.of(row("a", DumIndexingStatus.INDEXED)));

        assertThat(context.forgetUnindexed("src", "CATALOG", List.of("Site"))).isFalse();

        verify(indexingService, never()).deleteAll(any());
    }

    /**
     * D382: the index is asked by the source_apps value the documents carry, not the source name.
     * Two DB sources on one site share it, so the answer holds the other's documents too.
     */
    @Test
    void forgetUnindexedAsksTheIndexByTheStampedValue() {
        when(indexingPlugin.inventory("Site", "dumont-jdbc")).thenReturn(Optional.of(List.of(
                new DumIndexInventoryEntry("a", null, null),
                new DumIndexInventoryEntry("other-source-row", null, null))));
        when(indexingService.getAllBySourceAndProvider("src", "JDBC"))
                .thenReturn(List.of(row("a", DumIndexingStatus.INDEXED)));

        assertThat(context.forgetUnindexed("src", "JDBC", List.of("Site"), "dumont-jdbc")).isFalse();

        verify(indexingPlugin, never()).inventory("Site", "src");
        verify(indexingService, never()).deleteAll(any());
    }

    /**
     * D382: documents stamped with another value read as an empty answer. The unfiltered inventory
     * holds the sent ids, so only the row the site really lacks is forgotten, not the whole ledger.
     */
    @Test
    void aStampThatDisagreesIsCheckedAgainstTheWholeSite() {
        when(indexingPlugin.inventory("Site", "src")).thenReturn(Optional.of(List.of()));
        when(indexingPlugin.inventory("Site", null)).thenReturn(Optional.of(List.of(
                new DumIndexInventoryEntry("a", null, null), new DumIndexInventoryEntry("other", null, null))));
        DumConnectorIndexingModel lost = row("b", DumIndexingStatus.INDEXED);
        when(indexingService.getAllBySourceAndProvider("src", "CATALOG"))
                .thenReturn(List.of(row("a", DumIndexingStatus.INDEXED), lost));

        assertThat(context.forgetUnindexed("src", "CATALOG", List.of("Site"), "src")).isTrue();

        verify(indexingService).deleteAll(List.of(lost));
    }

    /** D382: a site holding none of the sent ids, filtered or not, lost them: every row is forgotten. */
    @Test
    void aSiteThatLostEverythingIsNotMistakenForADisagreeingStamp() {
        when(indexingPlugin.inventory("Site", "src")).thenReturn(Optional.of(List.of()));
        when(indexingPlugin.inventory("Site", null))
                .thenReturn(Optional.of(List.of(new DumIndexInventoryEntry("other", null, null))));
        List<DumConnectorIndexingModel> rows = List.of(row("a", DumIndexingStatus.INDEXED),
                row("b", DumIndexingStatus.INDEXED));
        when(indexingService.getAllBySourceAndProvider("src", "CATALOG")).thenReturn(rows);

        assertThat(context.forgetUnindexed("src", "CATALOG", List.of("Site"), "src")).isTrue();

        verify(indexingService).deleteAll(rows);
    }

    /** D341: an unreadable index is not an empty one — the ledger stays as it is. */
    @Test
    void forgetUnindexedKeepsTheLedgerWhenTheIndexCannotAnswer() {
        when(indexingPlugin.inventory("Site", "src")).thenReturn(Optional.empty());

        assertThat(context.forgetUnindexed("src", "CATALOG", List.of("Site"))).isFalse();

        verify(indexingService, never()).deleteAll(any());
    }

    private static DumJobItemWithSession jobItem(String id) {
        Map<String, Object> attrs = new HashMap<>();
        if (id != null) {
            attrs.put("id", id);
        }
        TurSNJobItem item = new TurSNJobItem(TurSNJobAction.CREATE, List.of("Sample"), Locale.US,
                attrs);
        return new DumJobItemWithSession(item, new DumConnectorSession("wknd", "turing", Locale.US),
                Set.of(), false);
    }

    @Test
    void getObjectIdByDependencyReturnsEmptyForNoInput() {
        assertThat(context.getObjectIdByDependency("s", "p", null)).isEmpty();
        assertThat(context.getObjectIdByDependency("s", "p", List.of())).isEmpty();
        verify(indexingService, never()).findByDependencies(any(), any(), any());
    }

    @Test
    void getObjectIdByDependencyDeduplicates() {
        when(indexingService.findByDependencies("s", "p", List.of("d1")))
                .thenReturn(List.of("a", "a", "b"));
        assertThat(context.getObjectIdByDependency("s", "p", List.of("d1")))
                .containsExactly("a", "b");
    }

    @Test
    void addJobItemQueuesAndProcessesWhenIdPresent() {
        assertThat(context.addJobItem(jobItem("c1"))).isTrue();
        verify(processingChain).process(any(DumJobItemWithSession.class), any());
    }

    @Test
    void addJobItemReturnsFalseWhenIdMissing() {
        assertThat(context.addJobItem(jobItem(null))).isFalse();
        verify(processingChain, never()).process(any(), any());
    }

    @Test
    void addJobItemReturnsFalseWhenJobItemNull() {
        DumJobItemWithSession jobItem = new DumJobItemWithSession(null,
                new DumConnectorSession("wknd", "turing", Locale.US), Set.of(), false);
        assertThat(context.addJobItem(jobItem)).isFalse();
    }

    @Test
    void finishIndexingStandaloneFlushesOnceWithoutStats() {
        DumConnectorSession session = new DumConnectorSession("wknd", "turing", Locale.US);

        context.finishIndexing(session, true);

        verify(batchProcessor, times(1)).flush();
        verify(indexingService, never()).completeIndexingStats(any(), any());
        verify(indexingService).finishProcessing("wknd");
    }

    /** D341: a full disk ends the run partial with the reason, unswept, and releases its lock. */
    @Test
    void aRefusedFlushEndsTheRunPartialWithoutTheSweep() {
        DumConnectorSession session = new DumConnectorSession("wknd", "turing", Locale.US);
        doThrow(new DumQueueDiskFullException("the queue's disk is over its limit: 97% used"))
                .when(batchProcessor).flush();
        when(indexingService.hasRunOutcome("wknd", "turing")).thenReturn(true);

        context.finishIndexing(session, false);

        verify(indexingService).recordRunOutcome("wknd", "turing", true,
                List.of("stopped: the queue's disk is over its limit: 97% used"), List.of());
        verify(indexingService, never()).getShouldBeDeIndexedList(any());
        verify(indexingService).completeIndexingStats("wknd", "turing");
        verify(indexingService).finishProcessing("wknd");
        verify(batchProcessor, times(1)).flush();
    }

    @Test
    void aStandaloneFinishWithARecordedOutcomeStillWritesTheRunsStats() {
        // D96: a tracked run that stopped short gets a stats row saying so, without the sweep.
        DumConnectorSession session = new DumConnectorSession("wknd", "turing", Locale.US);
        when(indexingService.hasRunOutcome("wknd", "turing")).thenReturn(true);

        context.recordRunOutcome(session, true, List.of("stopped at the call cap of 20 per run"));
        context.finishIndexing(session, true);

        verify(indexingService).recordRunOutcome("wknd", "turing", true,
                List.of("stopped at the call cap of 20 per run"), List.of());
        verify(indexingService).completeIndexingStats("wknd", "turing");
        verify(indexingService, never()).getShouldBeDeIndexedList(any());
    }

    @Test
    void aRunEndedWithoutASessionReleasesItsLock() {
        // D132: an AEM run with no enabled environment must not leave the source "already running".
        context.endRunWithoutSession("wknd");

        verify(indexingService).finishProcessing("wknd");
    }

    @Test
    void aRunsWarningsReachTheIndexingService() {
        // D130: a complete run can warn without being partial.
        DumConnectorSession session = new DumConnectorSession("wknd", "turing", Locale.US);

        context.recordRunOutcome(session, false, List.of(),
                List.of("new postings fell 92% under the 7-day median"));

        verify(indexingService).recordRunOutcome("wknd", "turing", false, List.of(),
                List.of("new postings fell 92% under the 7-day median"));
    }

    @Test
    void finishIndexingNonStandaloneDeindexesAndRecordsStats() {
        DumConnectorSession session = new DumConnectorSession("wknd", "turing", Locale.US);
        when(indexingService.getShouldBeDeIndexedList(session)).thenReturn(List.of());

        context.finishIndexing(session, false);

        verify(batchProcessor, times(2)).flush();
        verify(indexingService).completeIndexingStats("wknd", "turing");
        verify(indexingService).finishProcessing("wknd");
    }

    @Test
    void finishIndexingNonStandaloneCreatesDeleteJobsForDeindexedItems() {
        DumConnectorSession session = new DumConnectorSession("wknd", "turing", Locale.US);
        DumConnectorIndexingModel stale = org.mockito.Mockito.mock(DumConnectorIndexingModel.class);
        when(stale.getObjectId()).thenReturn("/content/gone");
        when(stale.getSites()).thenReturn(List.of("Sample"));
        when(stale.getLocale()).thenReturn(Locale.US);
        when(indexingService.getShouldBeDeIndexedList(session)).thenReturn(List.of(stale));

        context.finishIndexing(session, false);

        // D69: the delete job carries the session that queued it, so a drain another source asks
        // for still files this row under 'wknd'.
        ArgumentCaptor<DumJobItemWithSession> deferred =
                ArgumentCaptor.forClass(DumJobItemWithSession.class);
        verify(batchProcessor).addDeferred(deferred.capture());
        assertThat(deferred.getValue().session()).isSameAs(session);
        assertThat(deferred.getValue().turSNJobItem().getId()).isEqualTo("/content/gone");
        verify(indexingService).deleteContentsToBeDeIndexed(session);
    }

    private static DumConnectorIndexingModel row(String source, Locale locale, String... sites) {
        return DumConnectorIndexingModel.builder().objectId("job-1").provider("turing").source(source)
                .locale(locale).sites(new java.util.ArrayList<>(List.of(sites))).build();
    }

    private List<DumJobItemWithSession> sweep(DumConnectorSession session, DumConnectorIndexingModel stale,
            List<DumConnectorIndexingModel> others) {
        when(indexingService.getShouldBeDeIndexedList(session)).thenReturn(List.of(stale));
        when(indexingService.findAllByProviderAndObjectIdIn("turing", List.of("job-1"))).thenReturn(others);

        context.finishIndexing(session, false);

        ArgumentCaptor<DumJobItemWithSession> deferred = ArgumentCaptor.forClass(DumJobItemWithSession.class);
        verify(batchProcessor, org.mockito.Mockito.atLeast(0)).addDeferred(deferred.capture());
        verify(indexingService).deleteContentsToBeDeIndexed(session);
        return deferred.getAllValues();
    }

    @Test
    void aDocumentAnotherSourceStillTracksIsNotDeleted() {
        // D111: adzuna stopped publishing job-1, jooble still tracks it on the same site and locale.
        DumConnectorSession session = new DumConnectorSession("adzuna", "turing", Locale.US);

        List<DumJobItemWithSession> deletes = sweep(session, row("adzuna", Locale.US, "Sample"),
                List.of(row("adzuna", Locale.US, "Sample"), row("jooble", Locale.US, "Sample")));

        assertThat(deletes).isEmpty();
    }

    @Test
    void onlyTheSitesNoOtherSourceTracksAreDeleted() {
        DumConnectorSession session = new DumConnectorSession("adzuna", "turing", Locale.US);

        List<DumJobItemWithSession> deletes = sweep(session, row("adzuna", Locale.US, "Sample", "Other"),
                List.of(row("jooble", Locale.US, "Sample")));

        assertThat(deletes).hasSize(1);
        assertThat(deletes.get(0).turSNJobItem().getSiteNames()).containsExactly("Other");
    }

    @Test
    void anotherSourceInAnotherLocaleDoesNotKeepTheDocument() {
        DumConnectorSession session = new DumConnectorSession("adzuna", "turing", Locale.US);

        List<DumJobItemWithSession> deletes = sweep(session, row("adzuna", Locale.US, "Sample"),
                List.of(row("jooble", Locale.of("pt", "BR"), "Sample")));

        assertThat(deletes).hasSize(1);
        assertThat(deletes.get(0).turSNJobItem().getSiteNames()).containsExactly("Sample");
    }

    @Test
    void theSessionHearsOfEachDocumentTheSweepDeletesAndNotOfOnesItKeeps() {
        // D113
        List<String> heard = new java.util.ArrayList<>();
        DumConnectorSession session = new DumConnectorSession("adzuna", "turing", Locale.US)
                .onDeindex((id, sites, locale) -> heard.add(id + " " + sites + " " + locale));
        DumConnectorIndexingModel gone = DumConnectorIndexingModel.builder().objectId("job-2").provider("turing")
                .source("adzuna").locale(Locale.US).sites(new java.util.ArrayList<>(List.of("Sample"))).build();
        when(indexingService.getShouldBeDeIndexedList(session))
                .thenReturn(List.of(row("adzuna", Locale.US, "Sample"), gone));
        when(indexingService.findAllByProviderAndObjectIdIn("turing", List.of("job-1", "job-2")))
                .thenReturn(List.of(row("jooble", Locale.US, "Sample")));

        context.finishIndexing(session, false);

        assertThat(heard).containsExactly("job-2 [Sample] en_US");
    }

    @Test
    void aFailingListenerDoesNotStopTheSweep() {
        DumConnectorSession session = new DumConnectorSession("adzuna", "turing", Locale.US)
                .onDeindex((id, sites, locale) -> {
                    throw new IllegalStateException("boom");
                });
        when(indexingService.getShouldBeDeIndexedList(session)).thenReturn(List.of(row("adzuna", Locale.US, "Sample")));

        context.finishIndexing(session, false);

        verify(batchProcessor).addDeferred(any());
        verify(indexingService).deleteContentsToBeDeIndexed(session);
        verify(indexingService).completeIndexingStats("adzuna", "turing");
    }

    @Test
    void getIndexingItemDelegates() {
        when(indexingService.getIndexingItem("o", "s", "p")).thenReturn(List.of());
        assertThat(context.getIndexingItem("o", "s", "p")).isEmpty();
    }
}
