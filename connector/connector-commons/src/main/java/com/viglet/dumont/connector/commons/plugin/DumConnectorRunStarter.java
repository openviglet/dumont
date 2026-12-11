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

package com.viglet.dumont.connector.commons.plugin;

import java.util.Map;

/**
 * The one way a whole-source run starts, as a plugin's own source API sees it (roadmap
 * <strong>D379</strong>). The connector app implements it with the run service the generic
 * {@code index/{name}/all} and the scheduler already use, so a run started from a plugin's API
 * takes the source's run lock and leaves the same stats row as any other.
 */
public interface DumConnectorRunStarter {

    /** How a start request ended. */
    enum RunStart {
        STARTED, ALREADY_RUNNING
    }

    /**
     * Takes the source's run lock and tracks the start in the caller's thread, then runs
     * {@link DumConnectorPlugin#indexAll(String)} in the background, so the caller can answer at
     * once and still know whether the run began.
     *
     * @return {@link RunStart#ALREADY_RUNNING} when a run already holds the source, and nothing
     *         else happens; {@link RunStart#STARTED} once the run is handed off
     */
    RunStart startIndexAllInBackground(DumConnectorPlugin plugin, String source);

    /**
     * The body a start answers with, the same one {@code index/{name}/all} returns: {@code sent}
     * for a run that began, {@code already running} for one refused (answered with 409).
     */
    static Map<String, String> statusBody(RunStart start) {
        return Map.of("status", start == RunStart.ALREADY_RUNNING ? "already running" : "sent");
    }
}
