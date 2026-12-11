/*
 * Copyright (C) 2016-2026 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.viglet.dumont.connector.plugin.db;

import java.util.Optional;

import org.springframework.stereotype.Component;

import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter;
import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter.RunStart;
import com.viglet.dumont.connector.plugin.db.persistence.repository.DumDbSourceRepository;

import lombok.extern.slf4j.Slf4j;

/**
 * Entry point for the DB connector's {@code /{id}/indexAll} API. The full import runs
 * through the structured-source SPI ({@link DumDbPlugin#indexAll(String)}); this resolves the
 * source by its persistence id and starts the run through the connector's run service (D379), so
 * it takes the source's run lock and leaves a stats row, while the request returns at once.
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
@Slf4j
@Component
public class DumDbPluginProcess {

    private final DumDbSourceRepository dumDbSourceRepository;
    private final DumDbPlugin dumDbPlugin;
    private final DumConnectorRunStarter runStarter;

    public DumDbPluginProcess(DumDbSourceRepository dumDbSourceRepository, DumDbPlugin dumDbPlugin,
            DumConnectorRunStarter runStarter) {
        this.dumDbSourceRepository = dumDbSourceRepository;
        this.dumDbPlugin = dumDbPlugin;
        this.runStarter = runStarter;
    }

    /**
     * Starts a run of the source with this persistence id, in the background.
     *
     * @return empty when no source has the id; otherwise whether the run began or one already
     *         holds the source
     */
    public Optional<RunStart> indexAllById(String sourceId) {
        return dumDbSourceRepository.findById(sourceId).map(source -> {
            log.info("Starting DB import for source: {}", source.getName());
            return runStarter.startIndexAllInBackground(dumDbPlugin, source.getName());
        });
    }
}
