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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.viglet.dumont.connector.commons.DumConnectorContext;
import com.viglet.dumont.connector.commons.DumConnectorSession;
import com.viglet.dumont.connector.commons.domain.DumConnectorIndexing;
import com.viglet.dumont.connector.commons.domain.DumJobItemWithSession;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredRecord;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSchema;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSource;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSourcePlugin;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSourceProvider;
import com.viglet.dumont.connector.commons.spi.structured.enrich.DumEnricher;
import com.viglet.dumont.connector.commons.spi.structured.enrich.DumEnrichmentChain;
import com.viglet.dumont.connector.commons.spi.structured.enrich.DumPending;
import com.viglet.dumont.connector.commons.spi.structured.enrich.DumPendingEnrichmentStore;
import com.viglet.dumont.connector.enrich.DumJpaPendingEnrichmentStore;
import com.viglet.dumont.connector.persistence.repository.DumPendingEnrichmentRepository;
import com.viglet.dumont.connector.plugin.DumConnectorPluginRegistry;
import com.viglet.dumont.connector.service.DumConnectorRunLauncher;

/**
 * An asynchronous enricher's service answers over REST, and the wait it answers is kept in the
 * database, so it survives a restart (roadmap D358).
 */
@SpringBootTest
class DumConnectorEnrichmentApiTest {

    private static final String URL = "/api/v2/connector/enrichment/{id}";
    private static final DumStructuredSchema SCHEMA = DumStructuredSchema.builder()
            .string("title").string("label").build();

    @Autowired
    private DumPendingEnrichmentRepository repository;
    @Autowired
    private DumJpaPendingEnrichmentStore store;

    private final List<DumStructuredRecord> records = List.of(rec("1", "Report"), rec("2", "Memo"));
    private CapturingContext context;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        context = new CapturingContext(store, null);
        mvc = mvcFor(new Plugin(context));
    }

    @Test
    void aWaitSurvivesARestartAndIsAnsweredOverRest() throws Exception {
        new Plugin(context).indexAll("docs");
        assertTrue(context.items.isEmpty(), "both records wait on the classifier");

        // A restart: a new store over the same table, a new plugin, nothing kept in memory.
        DumPendingEnrichmentStore restarted = new DumJpaPendingEnrichmentStore(repository);
        CapturingContext after = new CapturingContext(restarted, null);
        mvc = mvcFor(new Plugin(after));

        mvc.perform(post(URL, "job-1").contentType(MediaType.APPLICATION_JSON).content("{\"label\":\"finance\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("accepted"));

        assertEquals(1, after.items.size(), "the answered record is published");
        assertTrue(restarted.find("docs", "1", "classifier").isEmpty(), "its wait is closed");
        assertTrue(restarted.find("docs", "2", "classifier").isPresent(), "the other still waits");
    }

    @Test
    void anAnswerToAWaitAlreadyClosedIsGone() throws Exception {
        new Plugin(context).indexAll("docs");
        mvc.perform(post(URL, "job-1").contentType(MediaType.APPLICATION_JSON).content("{\"label\":\"finance\"}"))
                .andExpect(status().isAccepted());

        mvc.perform(post(URL, "job-1").contentType(MediaType.APPLICATION_JSON).content("{\"label\":\"again\"}"))
                .andExpect(status().isGone());
    }

    @Test
    void anAnswerAfterTheLimitIsGone() throws Exception {
        CapturingContext limited = new CapturingContext(store, Duration.ofHours(1));
        mvc = mvcFor(new Plugin(limited));
        store.pending("docs", "1", "classifier", "job-1", Instant.now().minus(Duration.ofHours(2)));

        mvc.perform(post(URL, "job-1").contentType(MediaType.APPLICATION_JSON).content("{\"label\":\"late\"}"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.status").value("gone"));
        assertTrue(limited.items.isEmpty());
    }

    @Test
    void anAnswerForARecordDeletedSinceIsGone() throws Exception {
        new Plugin(context).indexAll("docs");
        store.removeRecord("docs", "1");

        mvc.perform(post(URL, "job-1").contentType(MediaType.APPLICATION_JSON).content("{\"label\":\"x\"}"))
                .andExpect(status().isGone());
        assertTrue(context.items.isEmpty());
    }

    @Test
    void anUnknownCorrelationIdIsNotFound() throws Exception {
        mvc.perform(post(URL, "job-404").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void aFieldTheSchemaDoesNotDeclareIsRefusedAndNothingStored() throws Exception {
        new Plugin(context).indexAll("docs");

        mvc.perform(post(URL, "job-1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"finance\",\"ghost\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields[0]").value("ghost"));
        assertFalse(store.find("docs", "1", "classifier").orElseThrow().answered());
    }

    @Test
    void closedWaitsAreForgottenAfterTheRetention() {
        store.pending("docs", "1", "classifier", "job-1", Instant.now());
        store.remove("docs", "1", "classifier");
        repository.findAll().forEach(row -> {
            row.setClosedAt(Instant.now().minus(Duration.ofDays(31)));
            repository.save(row);
        });

        store.purgeClosed();

        assertTrue(store.byCorrelation("job-1").isEmpty());
    }

    // --- helpers -------------------------------------------------------------------------------

    private static MockMvc mvcFor(Plugin plugin) {
        DumPendingEnrichmentStore storeOf = plugin.context.pendingEnrichmentStore();
        return MockMvcBuilders.standaloneSetup(new DumConnectorEnrichmentApi(storeOf,
                new DumConnectorPluginRegistry(List.of(plugin)), new DumConnectorRunLauncher())).build();
    }

    private static DumStructuredRecord rec(String id, String title) {
        return DumStructuredRecord.builder(id, SCHEMA).set("title", title).build();
    }

    /** Submits every record to a slow service and answers with its job id. */
    private static final class Classifier implements DumEnricher {
        @Override
        public String name() {
            return "classifier";
        }

        @Override
        public Map<String, Object> enrich(DumStructuredSource source, DumStructuredRecord rec) {
            return DumPending.answer("job-" + rec.id());
        }
    }

    private final class Plugin extends DumStructuredSourcePlugin {
        private final CapturingContext context;

        Plugin(CapturingContext context) {
            super(context, DumEnrichmentChain.of(new Classifier()));
            this.context = context;
        }

        @Override
        protected DumStructuredSourceProvider provider() {
            DumStructuredSource source = new DumStructuredSource() {
                @Override
                public String getSourceName() {
                    return "docs";
                }

                @Override
                public String getProviderName() {
                    return "TEST";
                }

                @Override
                public Collection<String> getSiteNames() {
                    return List.of();
                }

                @Override
                public DumStructuredSchema schema() {
                    return SCHEMA;
                }

                @Override
                public List<String> discover() {
                    return records.stream().map(DumStructuredRecord::id).toList();
                }

                @Override
                public Optional<DumStructuredRecord> extract(String contentId) {
                    return records.stream().filter(r -> r.id().equals(contentId)).findFirst();
                }
            };
            return new DumStructuredSourceProvider() {
                @Override
                public String getProviderName() {
                    return "TEST";
                }

                @Override
                public Collection<String> sourceNames() {
                    return List.of("docs");
                }

                @Override
                public Optional<DumStructuredSource> resolve(String sourceName) {
                    return "docs".equals(sourceName) ? Optional.of(source) : Optional.empty();
                }
            };
        }
    }

    /** A context that waits in the given store and captures what is published. */
    private static final class CapturingContext implements DumConnectorContext {
        private final DumPendingEnrichmentStore pendingStore;
        private final Duration limit;
        private final List<DumJobItemWithSession> items = new ArrayList<>();

        CapturingContext(DumPendingEnrichmentStore pendingStore, Duration limit) {
            this.pendingStore = pendingStore;
            this.limit = limit;
        }

        @Override
        public DumPendingEnrichmentStore pendingEnrichmentStore() {
            return pendingStore;
        }

        @Override
        public Duration pendingEnrichmentLimit() {
            return limit;
        }

        @Override
        public boolean addJobItem(DumJobItemWithSession item) {
            return items.add(item);
        }

        @Override
        public void finishIndexing(DumConnectorSession session, boolean standalone) {
            // nothing to finish
        }

        @Override
        public List<DumConnectorIndexing> getIndexingItem(String objectId, String source, String provider) {
            return List.of();
        }

        @Override
        public List<String> getObjectIdByDependency(String source, String provider,
                List<String> dependenciesObjectIdList) {
            return List.of();
        }
    }
}
