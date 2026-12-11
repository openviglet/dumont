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

package com.viglet.dumont.connector.domain;

import java.time.Instant;

import com.viglet.dumont.connector.persistence.model.DumConnectorIndexingStatsModel;
import com.viglet.dumont.connector.persistence.model.DumConnectorIndexingStatsModel.OperationType;

/**
 * Where a source's whole-source run stands (roadmap <strong>D379</strong>): what a caller that
 * started one polls until it ends, instead of guessing from the index's document count.
 *
 * @param source    the source name
 * @param state     {@code running} while a run holds the source, else {@code idle}
 * @param startedAt when the current run started; {@code null} when idle, or when the run was not
 *                  started through the run service (a per-id update)
 * @param operation the current run's operation, {@code null} under the same conditions
 * @param lastRun   the most recent finished run's stats row (start, end, document count, whether it
 *                  was partial, its notes and warnings), or {@code null} before the first one
 */
public record DumConnectorRunState(String source, String state, Instant startedAt,
        OperationType operation, DumConnectorIndexingStatsModel lastRun) {

    public static final String RUNNING = "running";
    public static final String IDLE = "idle";
}
