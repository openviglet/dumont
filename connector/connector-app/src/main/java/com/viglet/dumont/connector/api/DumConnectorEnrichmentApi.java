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

package com.viglet.dumont.connector.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSourcePlugin;
import com.viglet.dumont.connector.commons.spi.structured.enrich.DumEnrichmentAnswer;
import com.viglet.dumont.connector.commons.spi.structured.enrich.DumPendingEnrichmentStore;
import com.viglet.dumont.connector.plugin.DumConnectorPluginRegistry;
import com.viglet.dumont.connector.service.DumConnectorRunLauncher;

import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;

/**
 * Where an asynchronous enricher's service answers (roadmap <strong>D358</strong>). The service was
 * handed a correlation id when the enricher submitted the work; it posts the contributions, a map of
 * the source's schema fields, under that id. Dumont stores them and re-indexes the record in the
 * background, merging them through the same schema-bound builder as any enricher's.
 *
 * <ul>
 * <li>202: stored, the record is being re-indexed.</li>
 * <li>400: the body names fields the source's schema does not declare; nothing was stored.</li>
 * <li>404: no wait was ever recorded under that id (or it was forgotten long ago).</li>
 * <li>410: the wait is over: its limit passed, the record or its source left. The answer is
 * dropped.</li>
 * </ul>
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
@Slf4j
@RestController
@RequestMapping("/api/v2/connector/enrichment")
@Tag(name = "Asynchronous enrichment", description = "Answers to enrichers that finish later")
public class DumConnectorEnrichmentApi {

    private static final String STATUS_KEY = "status";

    private final DumPendingEnrichmentStore store;
    private final DumConnectorPluginRegistry pluginRegistry;
    private final DumConnectorRunLauncher launcher;

    public DumConnectorEnrichmentApi(DumPendingEnrichmentStore store, DumConnectorPluginRegistry pluginRegistry,
            DumConnectorRunLauncher launcher) {
        this.store = store;
        this.pluginRegistry = pluginRegistry;
        this.launcher = launcher;
    }

    @PostMapping("{correlationId}")
    public ResponseEntity<Map<String, Object>> answer(@PathVariable String correlationId,
            @RequestBody(required = false) Map<String, Object> contributions) {
        Optional<DumPendingEnrichmentStore.Wait> found = store.byCorrelation(correlationId);
        if (found.isEmpty()) {
            return status(HttpStatus.NOT_FOUND, "unknown correlation id",
                    "No enrichment ever waited under '" + correlationId + "'");
        }
        DumPendingEnrichmentStore.Wait wait = found.get();
        Optional<DumStructuredSourcePlugin> plugin = wait.closed() ? Optional.empty()
                : pluginRegistry.findBySource(wait.source())
                        .filter(DumStructuredSourcePlugin.class::isInstance)
                        .map(DumStructuredSourcePlugin.class::cast);
        if (plugin.isEmpty()) {
            return gone(wait);
        }
        DumEnrichmentAnswer answer = plugin.get().answerEnrichment(wait.source(), wait.recordId(),
                wait.enricher(), correlationId, contributions);
        return switch (answer.status()) {
            case UNDECLARED -> {
                Map<String, Object> body = body("undeclared fields",
                        "The source '" + wait.source() + "' declares no field named " + answer.undeclared());
                body.put("fields", answer.undeclared());
                yield ResponseEntity.badRequest().body(body);
            }
            case GONE -> gone(wait);
            case ACCEPTED -> {
                DumStructuredSourcePlugin owner = plugin.get();
                launcher.launch(() -> owner.indexById(wait.source(), List.of(wait.recordId())));
                yield ResponseEntity.status(HttpStatus.ACCEPTED).body(body("accepted",
                        "Record '" + wait.recordId() + "' of source '" + wait.source() + "' is being re-indexed"));
            }
        };
    }

    private static ResponseEntity<Map<String, Object>> gone(DumPendingEnrichmentStore.Wait wait) {
        return status(HttpStatus.GONE, "gone", "Record '" + wait.recordId() + "' of source '" + wait.source()
                + "' no longer waits on enricher '" + wait.enricher() + "': the answer was dropped");
    }

    private static ResponseEntity<Map<String, Object>> status(HttpStatus status, String code, String reason) {
        return ResponseEntity.status(status).body(body(code, reason));
    }

    private static Map<String, Object> body(String code, String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put(STATUS_KEY, code);
        body.put("reason", reason);
        return body;
    }
}
