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

import org.springframework.stereotype.Service;

import com.viglet.dumont.connector.commons.plugin.DumConnectorPlugin;
import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter;
import com.viglet.dumont.connector.persistence.model.DumConnectorIndexingStatsModel.OperationType;

import lombok.extern.slf4j.Slf4j;

/**
 * The one way a whole-source run starts, for the API, the scheduler and every plugin's own source
 * API alike (D124, D128, D379): take the source's run lock, track the start, and hand the run to its
 * plugin. The lock is released by {@code finishIndexing} when the run ends; a start that throws
 * before the plugin hands the run off releases it here, so a failed start never strands the source.
 */
@Slf4j
@Service
public class DumConnectorRunService implements DumConnectorRunStarter {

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
     * start that throws does: nothing else would.
     */
    @Override
    public RunStart startIndexAllInBackground(DumConnectorPlugin plugin, String source) {
        return begin(plugin, source, OperationType.INDEX_ALL, () -> launcher.launch(() -> {
            try {
                plugin.indexAll(source);
            } catch (RuntimeException e) {
                log.error("Run of source '{}' failed: {}", source, e.getMessage(), e);
                indexingService.finishProcessing(source);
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
        } catch (RuntimeException e) {
            indexingService.finishProcessing(source);
            throw e;
        }
        return RunStart.STARTED;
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
