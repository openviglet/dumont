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

package com.viglet.dumont.connector.plugin.catalog;

import java.util.Optional;

import org.springframework.stereotype.Service;

import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter;
import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter.RunStart;
import com.viglet.dumont.connector.plugin.catalog.persistence.repository.DumCatalogSourceRepository;

/**
 * Starts a catalog source's run from the REST API. The run goes through the connector's run
 * service (D379), so it takes the source's run lock and leaves a stats row like any other run,
 * while the HTTP call still returns at once. The structured indexing loop itself lives in
 * {@link DumCatalogPlugin}.
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
@Service
public class DumCatalogIndexer {

    private final DumCatalogSourceRepository sourceRepository;
    private final DumCatalogPlugin plugin;
    private final DumConnectorRunStarter runStarter;

    public DumCatalogIndexer(DumCatalogSourceRepository sourceRepository, DumCatalogPlugin plugin,
            DumConnectorRunStarter runStarter) {
        this.sourceRepository = sourceRepository;
        this.plugin = plugin;
        this.runStarter = runStarter;
    }

    /**
     * Starts a run of every record of the source with this entity id, in the background.
     *
     * @return empty when no source has the id; otherwise whether the run began or one already
     *         holds the source
     */
    public Optional<RunStart> indexAllById(String id) {
        return sourceRepository.findById(id)
                .map(source -> runStarter.startIndexAllInBackground(plugin, source.getName()));
    }
}
