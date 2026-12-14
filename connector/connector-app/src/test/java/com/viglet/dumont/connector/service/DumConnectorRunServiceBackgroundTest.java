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

package com.viglet.dumont.connector.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import com.viglet.dumont.connector.commons.plugin.DumConnectorPlugin;
import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter.RunStart;
import com.viglet.dumont.connector.persistence.model.DumConnectorIndexingStatsModel.OperationType;
import com.viglet.dumont.connector.service.DumConnectorIndexingService.PendingStats;

/**
 * D379: a plugin's own source API starts its run through the run service, so it takes the lock and
 * tracks the start in the caller's thread and runs the plugin in the background.
 */
class DumConnectorRunServiceBackgroundTest {

    /** Holds the run instead of running it, as the async proxy does until the executor gets to it. */
    private static final class HeldLauncher extends DumConnectorRunLauncher {
        private final List<Runnable> held = new ArrayList<>();

        @Override
        public void launch(Runnable run) {
            held.add(run);
        }

        void runAll() {
            held.forEach(Runnable::run);
        }
    }

    private DumConnectorIndexingService indexingService;
    private DumConnectorPlugin plugin;
    private HeldLauncher launcher;
    private DumConnectorRunService runService;

    @BeforeEach
    void setUp() {
        indexingService = mock(DumConnectorIndexingService.class);
        plugin = mock(DumConnectorPlugin.class);
        when(plugin.getProviderName()).thenReturn("turing");
        launcher = new HeldLauncher();
        runService = new DumConnectorRunService(indexingService, launcher);
    }

    @Test
    void takesTheLockAndTracksTheStartBeforeThePluginRuns() {
        when(indexingService.tryStartProcessing("src")).thenReturn(true);

        assertThat(runService.startIndexAllInBackground(plugin, "src")).isEqualTo(RunStart.STARTED);

        verify(indexingService).trackIndexingStart("src", "turing", OperationType.INDEX_ALL);
        verify(plugin, never()).indexAll(any());
        launcher.runAll();
        verify(plugin).indexAll("src");
        verify(indexingService, never()).finishProcessing("src");
    }

    @Test
    void aSecondStartWhileARunHoldsTheSourceIsRefusedAndRunsNothing() {
        when(indexingService.tryStartProcessing("src")).thenReturn(false);

        assertThat(runService.startIndexAllInBackground(plugin, "src"))
                .isEqualTo(RunStart.ALREADY_RUNNING);

        verify(indexingService, never()).trackIndexingStart(any(), any(), any());
        assertThat(launcher.held).isEmpty();
    }

    @Test
    void aRunThatThrowsInTheBackgroundReleasesTheLock() {
        when(indexingService.tryStartProcessing("src")).thenReturn(true);
        doThrow(new IllegalStateException("boom")).when(plugin).indexAll("src");

        runService.startIndexAllInBackground(plugin, "src");
        launcher.runAll();

        verify(indexingService).finishProcessing("src");
    }

    @Test
    void aRunThatThrowsAnErrorInTheBackgroundReleasesTheLockAndRecordsTheFailure() {
        when(indexingService.tryStartProcessing("src")).thenReturn(true);
        when(indexingService.pendingRun("src", "turing")).thenReturn(Optional.of(
                new PendingStats(Instant.now(), OperationType.INDEX_ALL)));
        doThrow(new NoClassDefFoundError("org/apache/tika/parser/ocr/TesseractOCRConfig"))
                .when(plugin).indexAll("src");

        runService.startIndexAllInBackground(plugin, "src");
        launcher.runAll();

        String note = "Run failed: java.lang.NoClassDefFoundError: "
                + "org/apache/tika/parser/ocr/TesseractOCRConfig";
        InOrder order = inOrder(indexingService);
        order.verify(indexingService).recordRunOutcome("src", "turing", true, List.of(note),
                List.of(note));
        order.verify(indexingService).completeIndexingStats("src", "turing");
        order.verify(indexingService).finishProcessing("src");
    }

    @Test
    void aSynchronousStartThatThrowsAnErrorReleasesTheLockAndRethrows() {
        when(indexingService.tryStartProcessing("src")).thenReturn(true);
        when(indexingService.pendingRun("src", "turing")).thenReturn(Optional.of(
                new PendingStats(Instant.now(), OperationType.INDEX_ALL)));
        doThrow(new NoClassDefFoundError("Missing")).when(plugin).indexAll("src");

        assertThatThrownBy(() -> runService.start(plugin, "src", OperationType.INDEX_ALL))
                .isInstanceOf(NoClassDefFoundError.class);

        verify(indexingService).completeIndexingStats("src", "turing");
        verify(indexingService).finishProcessing("src");
    }

    @Test
    void aFailureAfterTheRunClosedItsRecordWritesNoSecondOne() {
        when(indexingService.tryStartProcessing("src")).thenReturn(true);
        when(indexingService.pendingRun("src", "turing")).thenReturn(Optional.empty());
        doThrow(new IllegalStateException("late")).when(plugin).indexAll("src");

        runService.startIndexAllInBackground(plugin, "src");
        launcher.runAll();

        verify(indexingService, never()).completeIndexingStats(any(), any());
        verify(indexingService).finishProcessing("src");
    }

    @Test
    void aRecordThatCannotBeWrittenStillReleasesTheLock() {
        when(indexingService.tryStartProcessing("src")).thenReturn(true);
        when(indexingService.pendingRun("src", "turing")).thenReturn(Optional.of(
                new PendingStats(Instant.now(), OperationType.INDEX_ALL)));
        doThrow(new NoClassDefFoundError("Missing")).when(plugin).indexAll("src");
        doThrow(new IllegalStateException("db down")).when(indexingService)
                .completeIndexingStats("src", "turing");

        runService.startIndexAllInBackground(plugin, "src");
        launcher.runAll();

        verify(indexingService).finishProcessing("src");
    }

    @Test
    void theFailureNoteNamesTheClassAndBoundsTheMessage() {
        assertThat(DumConnectorRunService.failureNote(new OutOfMemoryError()))
                .isEqualTo("Run failed: java.lang.OutOfMemoryError");
        assertThat(DumConnectorRunService.failureNote(new IllegalStateException("x".repeat(2000))))
                .hasSize(500).endsWith("...");
    }

    @Test
    void aLaunchThatIsRejectedReleasesTheLock() {
        when(indexingService.tryStartProcessing("src")).thenReturn(true);
        DumConnectorRunService rejecting = new DumConnectorRunService(indexingService,
                new DumConnectorRunLauncher() {
                    @Override
                    public void launch(Runnable run) {
                        throw new IllegalStateException("queue full");
                    }
                });

        assertThatThrownBy(() -> rejecting.startIndexAllInBackground(plugin, "src"))
                .isInstanceOf(IllegalStateException.class);
        verify(indexingService).finishProcessing("src");
    }
}
