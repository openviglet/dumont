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

import java.util.List;

import org.springframework.stereotype.Service;

import com.viglet.dumont.connector.commons.plugin.DumConnectorPlugin;
import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter;
import com.viglet.dumont.connector.persistence.model.DumConnectorIndexingStatsModel.OperationType;

import lombok.extern.slf4j.Slf4j;

/**
 * The one way a whole-source run starts, for the API, the scheduler and every plugin's own source
 * API alike (D124, D128, D379): take the source's run lock, track the start, and hand the run to its
 * plugin. The lock is released by {@code finishIndexing} when the run ends; a start or a run that
 * throws, an {@link Error} included, releases it here and writes a failed run record (D385), so a
 * failure never strands the source.
 */
@Slf4j
@Service
public class DumConnectorRunService implements DumConnectorRunStarter {

    /** Within the 1000 characters the run record's note and warning columns hold. */
    private static final int MAX_NOTE = 500;

    private final DumConnectorIndexingService indexingService;
    private final DumConnectorRunLauncher launcher;

    public DumConnectorRunService(DumConnectorIndexingService indexingService,
            DumConnectorRunLauncher launcher) {
        this.indexingService = indexingService;
        this.launcher = launcher;
    }

    /** Starts a run and runs it in the caller's thread. */
    public RunStart start(DumConnectorPlugin plugin, String source, OperationType operation) {
        return begin(plugin, source, operation, () -> plugin.indexAll(source));
    }

    /**
     * {@inheritDoc}
     * <p>
     * A run that throws on the background thread releases the lock there, for the same reason a
     * start that throws does: nothing else would. An {@link Error} counts too (D385): a plugin missing
     * a class at runtime throws {@code NoClassDefFoundError}, which the async executor only logs.
     */
    @Override
    public RunStart startIndexAllInBackground(DumConnectorPlugin plugin, String source) {
        return begin(plugin, source, OperationType.INDEX_ALL, () -> launcher.launch(() -> {
            try {
                plugin.indexAll(source);
            } catch (RuntimeException | Error e) { // NOSONAR java:S1181 - an Error must release the source too (D385)
                log.error("Run of source '{}' failed: {}", source, e.getMessage(), e);
                abandon(plugin, source, e);
            }
        }));
    }

    private RunStart begin(DumConnectorPlugin plugin, String source, OperationType operation,
            Runnable run) {
        if (!indexingService.tryStartProcessing(source)) {
            return RunStart.ALREADY_RUNNING;
        }
        try {
            if (operation == OperationType.REINDEX_ALL) {
                indexingService.deleteByProviderAndSource(plugin.getProviderName(), source);
                // D345: and what the plugin keeps beside the ledger, or the run would skip again.
                plugin.resetState(source);
            }
            indexingService.trackIndexingStart(source, plugin.getProviderName(), operation);
            run.run();
        } catch (RuntimeException | Error e) { // NOSONAR java:S1181 - released, recorded and rethrown (D385)
            abandon(plugin, source, e);
            throw e;
        }
        return RunStart.STARTED;
    }

    /**
     * Ends a run that threw instead of finishing (D385). A run that ends well is released by
     * {@code finishIndexing}, so this runs on failure only: releasing on every exit would free the
     * source twice, or early for a plugin that hands its work to another thread. When the run's start
     * was tracked and nothing closed it, a partial run record is written whose warning names the
     * throwable, so the run endpoint answers idle with a last run saying what went wrong. The lock is
     * released whatever writing that record does.
     */
    private void abandon(DumConnectorPlugin plugin, String source, Throwable failure) {
        try {
            String provider = plugin.getProviderName();
            if (indexingService.pendingRun(source, provider).isPresent()) {
                List<String> reason = List.of(failureNote(failure));
                indexingService.recordRunOutcome(source, provider, true, reason, reason);
                indexingService.completeIndexingStats(source, provider);
            }
        } catch (RuntimeException e) {
            log.warn("Could not record the failed run of source '{}': {}", source, e.getMessage(), e);
        } finally {
            indexingService.finishProcessing(source);
        }
    }

    /** The run record's line for a run that threw: the class, and the message when there is one. */
    static String failureNote(Throwable failure) {
        String message = failure.getMessage();
        String note = "Run failed: " + failure.getClass().getName()
                + (message == null || message.isBlank() ? "" : ": " + message);
        return note.length() > MAX_NOTE ? note.substring(0, MAX_NOTE - 3) + "..." : note;
    }

    /**
     * Clears a source's indexing state without starting a run (roadmap <strong>D345</strong>): its
     * ledger rows and what its plugin keeps beside them. Takes the same run lock a run does, so it
     * is refused while one is in progress and no run can start halfway through it.
     *
     * @return {@link RunStart#ALREADY_RUNNING} when a run holds the source, else
     *         {@link RunStart#STARTED} once the state is cleared
     */
    public RunStart clearState(DumConnectorPlugin plugin, String source) {
        if (!indexingService.tryStartProcessing(source)) {
            return RunStart.ALREADY_RUNNING;
        }
        try {
            indexingService.deleteByProviderAndSource(plugin.getProviderName(), source);
            plugin.resetState(source);
        } finally {
            indexingService.finishProcessing(source);
        }
        return RunStart.STARTED;
    }
}
