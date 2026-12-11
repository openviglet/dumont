/*
 * Copyright (C) 2016-2024 the original author or authors.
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

package com.viglet.dumont.connector.plugin.aem.executor;

import org.springframework.stereotype.Component;

import com.viglet.dumont.connector.commons.DumConnectorContext;
import com.viglet.dumont.connector.plugin.aem.command.IndexingCommand;
import com.viglet.dumont.connector.plugin.aem.context.DumAemSession;

import lombok.extern.slf4j.Slf4j;

/**
 * Executor for standalone indexing commands, the paths an event or a request names. A full run
 * is the structured run, under the connector's lock (roadmap D381).
 * 
 * @author Alexandre Oliveira
 * @since 2026.1
 */
@Slf4j
@Component
public class IndexingExecutor {

    private final DumConnectorContext connectorContext;

    public IndexingExecutor(DumConnectorContext connectorContext) {
        this.connectorContext = connectorContext;
    }

    /**
     * Executes a standalone command without exclusive lock.
     * Multiple standalone commands can run concurrently for the same source.
     *
     * @param command the command to execute
     */
    public void executeStandalone(IndexingCommand command) {
        executeStandalone(command, null);
    }

    /**
     * Executes a standalone command and runs a post-action before finishing.
     * The post-action runs inside the same lifecycle, so any items it adds to
     * the batch processor are flushed by the final {@code finish} call.
     *
     * @param command    the command to execute
     * @param postAction optional action to run after the command and before finish
     */
    public void executeStandalone(IndexingCommand command, Runnable postAction) {
        try {
            log.info("Starting standalone execution: {}", command.getDescription());
            command.execute();
            if (postAction != null) {
                postAction.run();
            }
            finish(command.getSession(), true);
        } catch (Exception e) {
            log.error("Error executing {}: {}", command.getDescription(), e.getMessage(), e);
            throw e;
        }
    }

    /**
     * Finishes the indexing process and notifies the connector context.
     */
    private void finish(DumAemSession session, boolean standalone) {
        connectorContext.finishIndexing(session, standalone);
        log.info("Finished indexing for source: {} (standalone={})",
                session.getSource(), standalone);
    }
}
