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

package com.viglet.dumont.connector.plugin.assets;

import java.util.Optional;

import org.springframework.stereotype.Component;

import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter;
import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter.RunStart;
import com.viglet.dumont.connector.plugin.assets.persistence.repository.DumAssetsSourceRepository;

import lombok.extern.slf4j.Slf4j;

/**
 * Entry point for the Assets connector's {@code /{id}/indexAll} API. The full import runs
 * through the structured-source SPI ({@link DumAssetsPlugin#indexAll(String)}); this resolves the
 * source by its persistence id and starts the run through the connector's run service (D379), so
 * it takes the source's run lock and leaves a stats row, while the request returns at once (roadmap <strong>D22</strong>).
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
@Slf4j
@Component
public class DumAssetsPluginProcess {

    private final DumAssetsSourceRepository repository;
    private final DumAssetsPlugin plugin;
    private final DumConnectorRunStarter runStarter;

    public DumAssetsPluginProcess(DumAssetsSourceRepository repository, DumAssetsPlugin plugin,
            DumConnectorRunStarter runStarter) {
        this.repository = repository;
        this.plugin = plugin;
        this.runStarter = runStarter;
    }

    /**
     * Starts a run of the source with this persistence id, in the background.
     *
     * @return empty when no source has the id; otherwise whether the run began or one already
     *         holds the source
     */
    public Optional<RunStart> indexAllById(String sourceId) {
        return repository.findById(sourceId).map(source -> {
            log.info("Starting Assets import for source: {}", source.getName());
            return runStarter.startIndexAllInBackground(plugin, source.getName());
        });
    }
}
