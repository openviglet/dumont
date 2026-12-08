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

package com.viglet.dumont.connector.commons.spi.structured.resolve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.viglet.dumont.connector.commons.DumConnectorContext;
import com.viglet.dumont.connector.commons.DumConnectorSession;
import com.viglet.dumont.connector.commons.domain.DumConnectorIndexing;
import com.viglet.dumont.connector.commons.domain.DumJobItemWithSession;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredField;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredRecord;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSchema;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSource;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSourcePlugin;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSourceProvider;
import com.viglet.dumont.connector.commons.spi.structured.enrich.DumEnrichmentChain;
import com.viglet.dumont.connector.commons.spi.structured.provenance.DumFieldProvenance;
import com.viglet.dumont.connector.commons.spi.structured.provenance.DumProvenance;
import com.viglet.turing.client.sn.job.TurSNJobItem;
import com.viglet.turing.commons.se.field.TurSEFieldType;

/**
 * Plugin-level test for D18 (Done criteria): the same entity arriving from two sources indexes as one
 * canonical document with merged, provenance-tagged fields — each field citing the source that won it.
 * And D109: resolution holds across separate runs and through {@code indexAll}, and a source keeps
 * publishing a canonical document another source still carries.
 */
class DumCrossSourceResolutionPluginTest {

    private CapturingContext context;

    @BeforeEach
    void setUp() {
        context = new CapturingContext();
    }

    @Test
    void sameEntityFromTwoSourcesIndexesAsOneMergedCanonicalDocument() {
        // catalog-a knows the title; catalog-b (a mirror, code in a different case) knows the workload.
        FixtureSource catalogA = new FixtureSource("catalog-a", List.of("Sample-A"), Map.of(
                "a-1", fixture("CS101", "Algorithms", null)));
        FixtureSource catalogB = new FixtureSource("catalog-b", List.of("Sample-B"), Map.of(
                "b-7", fixture("cs101", null, "60h")));
        CatalogPlugin plugin = new CatalogPlugin(context, DumCanonicalKey.field("code"),
                catalogA, catalogB);

        plugin.crawl();

        assertEquals(List.of("cs101"), context.ids().stream().distinct().toList(),
                "the two source records collapse to a single canonical document");
        TurSNJobItem item = context.last("cs101");
        Map<String, Object> attributes = item.getAttributes();

        // Merged values: title from catalog-a, workload from catalog-b, code from the first contributor.
        assertEquals("Algorithms", attributes.get("title"));
        assertEquals("60h", attributes.get("workload"));
        assertEquals("CS101", attributes.get("code"));

        @SuppressWarnings("unchecked")
        List<String> tokens = (List<String>) attributes.get(DumProvenance.FIELD);
        assertTrue(tokens.contains("title|catalog-a|css|h1"),
                "the title field cites the source that supplied it");
        assertTrue(tokens.contains("workload|catalog-b|css|.workload"),
                "the workload field cites the other source that supplied it");

        // Each source holding a member publishes the document under its own sites (D109).
        assertEquals(List.of(List.of("Sample-A"), List.of("Sample-B")),
                context.items.stream().map(i -> i.turSNJobItem().getSiteNames()).toList());
    }

    @Test
    void firstContributorWinsAndIsNeverOverwritten() {
        // Both mirrors carry a title; the first to contribute keeps it, the later one does not replace it.
        FixtureSource catalogA = new FixtureSource("catalog-a", List.of("Sample-A"), Map.of(
                "a-1", fixture("CS101", "Algorithms", null)));
        FixtureSource catalogB = new FixtureSource("catalog-b", List.of("Sample-B"), Map.of(
                "b-7", fixture("CS101", "Intro to Algorithms", "60h")));
        CatalogPlugin plugin = new CatalogPlugin(context, DumCanonicalKey.field("code"),
                catalogA, catalogB);

        plugin.crawl();
        plugin.crawl();

        Map<String, Object> attributes = context.last("cs101").getAttributes();
        assertEquals("Algorithms", attributes.get("title"), "the first contributor's title is kept");
        assertEquals("60h", attributes.get("workload"), "the gap is still filled by the mirror");
        assertTrue(context.items.stream()
                .allMatch(i -> "Algorithms".equals(i.turSNJobItem().getAttributes().get("title"))),
                "no run of either source publishes the later contributor's title");
    }

    @Test
    void recordWithoutCanonicalKeyIsPublishedUnmerged() {
        FixtureSource catalog = new FixtureSource("catalog-a", List.of("Sample-A"), Map.of(
                "a-1", fixture(null, "Orphan course", "40h")));
        CatalogPlugin plugin = new CatalogPlugin(context, DumCanonicalKey.field("code"), catalog);

        plugin.crawl();

        assertEquals(1, context.items.size(), "an unkeyed record still indexes, on its own id");
        assertEquals("a-1", context.items.get(0).turSNJobItem().getAttributes().get("id"));
    }

    @Test
    void sourcesRunSeparatelyThroughIndexAllStillResolve() {
        FixtureSource catalogA = new FixtureSource("catalog-a", List.of("Sample-A"), Map.of(
                "a-1", fixture("CS101", "Algorithms", null)));
        FixtureSource catalogB = new FixtureSource("catalog-b", List.of("Sample-B"), Map.of(
                "b-7", fixture("cs101", null, "60h")));
        CatalogPlugin plugin = new CatalogPlugin(context, DumCanonicalKey.field("code"),
                catalogA, catalogB);

        plugin.indexAll("catalog-b");
        plugin.indexAll("catalog-a");

        Map<String, Object> attributes = context.last("cs101").getAttributes();
        assertEquals("Algorithms", attributes.get("title"), "catalog-a's run found catalog-b's member");
        assertEquals("60h", attributes.get("workload"));
        assertEquals("cs101", attributes.get("code"), "catalog-b was filed first, so its code wins");
    }

    @Test
    void aSourceKeepsPublishingADocumentAnotherSourceStillCarries() {
        FixtureSource catalogA = new FixtureSource("catalog-a", List.of("Sample-A"), Map.of(
                "a-1", fixture("CS101", "Algorithms", null)));
        FixtureSource catalogB = new FixtureSource("catalog-b", List.of("Sample-B"), Map.of(
                "b-7", fixture("CS101", "Intro to Algorithms", "60h")));
        CatalogPlugin plugin = new CatalogPlugin(context, DumCanonicalKey.field("code"),
                catalogA, catalogB);
        plugin.crawl();

        // D377: a source that lists nothing keeps its index, so it keeps an unrelated record.
        catalogA.keep("a-9", fixture("MA201", "Calculus", null));
        catalogA.forget("a-1");
        context.items.clear();
        plugin.indexAll("catalog-a");

        assertEquals(List.of("ma201", "cs101"), context.ids(),
                "catalog-a still publishes the document, so its own sweep does not delete it");
        Map<String, Object> attributes = context.last("cs101").getAttributes();
        assertEquals("Intro to Algorithms", attributes.get("title"),
                "a held member contributes nothing: the document is catalog-b's alone");
        assertEquals(List.of("Sample-A"), context.last("cs101").getSiteNames());
    }

    @Test
    void aDocumentLeavesOnceNoSourceHasAMember() {
        FixtureSource catalogA = new FixtureSource("catalog-a", List.of("Sample-A"), Map.of(
                "a-1", fixture("CS101", "Algorithms", null)));
        FixtureSource catalogB = new FixtureSource("catalog-b", List.of("Sample-B"), Map.of(
                "b-7", fixture("CS101", "Intro to Algorithms", "60h")));
        CatalogPlugin plugin = new CatalogPlugin(context, DumCanonicalKey.field("code"),
                catalogA, catalogB);
        plugin.crawl();

        catalogA.keep("a-9", fixture("MA201", "Calculus", null));
        catalogB.keep("b-9", fixture("PH101", "Physics", null));
        catalogA.forget("a-1");
        catalogB.forget("b-7");
        context.items.clear();
        plugin.indexAll("catalog-a");
        assertEquals(List.of("ma201", "cs101"), context.ids(), "catalog-b's member is live until its own run");

        context.items.clear();
        plugin.indexAll("catalog-b");
        plugin.indexAll("catalog-a");
        assertEquals(List.of("ph101", "ma201"), context.ids(),
                "with no live member left, neither source publishes it and their sweeps remove it");
    }

    @Test
    void aDroppedCanonicalDocumentReachesTheSourceWithWhatItLastPublished() {
        // D137: by the sweep every member row is deleted, so the run keeps the document for the hook.
        FixtureSource catalogA = new FixtureSource("catalog-a", List.of("Sample-A"), Map.of(
                "a-1", fixture("CS101", "Algorithms", null)));
        FixtureSource catalogB = new FixtureSource("catalog-b", List.of("Sample-B"), Map.of(
                "b-7", fixture("CS101", null, "60h")));
        CatalogPlugin plugin = new CatalogPlugin(context, DumCanonicalKey.field("code"),
                catalogA, catalogB);
        plugin.crawl();

        catalogA.keep("a-9", fixture("MA201", "Calculus", null));
        catalogB.keep("b-9", fixture("PH101", "Physics", null));
        catalogA.forget("a-1");
        catalogB.forget("b-7");
        plugin.indexAll("catalog-b");
        context.sweep("cs101");
        plugin.indexAll("catalog-a");

        assertEquals(1, catalogA.deindexed.size());
        DumStructuredRecord last = catalogA.deindexed.get("cs101").orElseThrow();
        assertEquals("Algorithms", last.values().get("title"), "the merged document, not one member");
        assertEquals("60h", last.values().get("workload"));
    }

    @Test
    void aDocumentResolutionDidNotDropArrivesWithNothingToSay() {
        FixtureSource catalog = new FixtureSource("catalog-a", List.of("Sample-A"), Map.of(
                "a-1", fixture(null, "Orphan course", "40h")));
        CatalogPlugin plugin = new CatalogPlugin(context, DumCanonicalKey.field("code"), catalog);
        context.sweep("a-1");

        plugin.indexAll("catalog-a");

        assertEquals(Map.of("a-1", Optional.empty()), catalog.deindexed);
    }

    @Test
    void aMergeCanCompleteAMandatoryFieldAcrossRuns() {
        // catalog-b's record has no title, which is mandatory: alone it is skipped, merged it publishes.
        FixtureSource catalogA = new FixtureSource("catalog-a", List.of("Sample-A"), Map.of(
                "a-1", fixture("CS101", "Algorithms", null)));
        FixtureSource catalogB = new FixtureSource("catalog-b", List.of("Sample-B"), Map.of(
                "b-7", fixture("CS101", null, "60h")));
        CatalogPlugin plugin = new CatalogPlugin(context, DumCanonicalKey.field("code"),
                catalogA, catalogB);

        plugin.indexAll("catalog-b");
        assertTrue(context.items.isEmpty(), "catalog-b's record alone misses the mandatory title");

        plugin.indexAll("catalog-a");
        plugin.indexAll("catalog-b");
        assertEquals(List.of(List.of("Sample-A"), List.of("Sample-B")),
                context.items.stream().map(i -> i.turSNJobItem().getSiteNames()).toList(),
                "once catalog-a filed the title, catalog-b's run publishes the merged document too");
    }

    @Test
    void aProviderCanKeepOneRecordWholeInsteadOfMerging() {
        // D110: the record with a workload wins whole; catalog-a's title is not mixed into it.
        FixtureSource catalogA = new FixtureSource("catalog-a", List.of("Sample-A"), Map.of(
                "a-1", fixture("CS101", "Algorithms", null)));
        FixtureSource catalogB = new FixtureSource("catalog-b", List.of("Sample-B"), Map.of(
                "b-7", fixture("CS101", "Intro to Algorithms", "60h")));
        CatalogPlugin plugin = new CatalogPlugin(context, DumCanonicalKey.field("code"), catalogA, catalogB)
                .withSurvivorship(DumSurvivorship.wholeRecord(Comparator.comparing(
                        (DumResolutionIndex.Member member) -> !member.rec().has("workload"))));

        plugin.crawl();
        plugin.indexAll("catalog-a");

        Map<String, Object> attributes = context.last("cs101").getAttributes();
        assertEquals("Intro to Algorithms", attributes.get("title"));
        assertEquals("60h", attributes.get("workload"));
        @SuppressWarnings("unchecked")
        List<String> tokens = (List<String>) attributes.get(DumProvenance.FIELD);
        assertTrue(tokens.contains("title|catalog-b|css|h1"), "every field cites the one source kept");
    }

    @Test
    void everyContributingSourceFinishesItsOwnSweptRun() {
        // D112: catalog-b's record merges into catalog-a's document, and catalog-b is still swept.
        FixtureSource catalogA = new FixtureSource("catalog-a", List.of("Sample-A"), Map.of(
                "a-1", fixture("CS101", "Algorithms", null)));
        FixtureSource catalogB = new FixtureSource("catalog-b", List.of("Sample-B"), Map.of(
                "b-7", fixture("cs101", null, "60h")));
        CatalogPlugin plugin = new CatalogPlugin(context, DumCanonicalKey.field("code"), catalogA, catalogB);

        plugin.crawl();

        assertEquals(List.of("catalog-a:swept", "catalog-b:swept"), context.finished);
    }

    @Test
    void aFailureWaveUnderResolutionFinishesStandaloneAndHoldsNothing() {
        // D112: the failure-wave guard applies on the resolution path, and a run it stops is not
        // read as the source no longer having its records.
        FixtureSource catalogA = new FixtureSource("catalog-a", List.of("Sample-A"), Map.of(
                "a-1", fixture("CS101", "Algorithms", null)));
        FixtureSource catalogB = new FixtureSource("catalog-b", List.of("Sample-B"), Map.of(
                "b-7", fixture("CS101", null, "60h")));
        CatalogPlugin plugin = new CatalogPlugin(context, DumCanonicalKey.field("code"), catalogA, catalogB);
        plugin.crawl();

        catalogB.failing = true;
        context.finished.clear();
        plugin.indexAll("catalog-b");
        assertEquals(List.of("catalog-b:standalone"), context.finished);

        context.items.clear();
        plugin.indexAll("catalog-a");
        assertEquals("60h", context.last("cs101").getAttributes().get("workload"),
                "catalog-b's member is still live after the stopped run");
    }

    // --- Fixtures --------------------------------------------------------------------------------

    private static final DumStructuredSchema SCHEMA = DumStructuredSchema.builder()
            .field(DumStructuredField.builder("code").type(TurSEFieldType.STRING).build())
            .field(DumStructuredField.builder("title").type(TurSEFieldType.TEXT).mandatory(true).build())
            .text("workload")
            .build();

    /** A small record spec: code (canonical key), title, workload — any may be absent (null). */
    private record Fixture(String code, String title, String workload) {
    }

    private static Fixture fixture(String code, String title, String workload) {
        return new Fixture(code, title, workload);
    }

    private static final class FixtureSource implements DumStructuredSource {
        private final String name;
        private final Collection<String> sites;
        private final Map<String, Fixture> fixtures;
        /** Every extract throws, as in a network blip. */
        boolean failing;
        /** What each deindexed document arrived with (D137). */
        final Map<String, Optional<DumStructuredRecord>> deindexed = new LinkedHashMap<>();

        @Override
        public void deindexed(String documentId, Optional<DumStructuredRecord> lastPublished) {
            deindexed.put(documentId, lastPublished);
        }

        FixtureSource(String name, Collection<String> sites, Map<String, Fixture> fixtures) {
            this.name = name;
            this.sites = sites;
            this.fixtures = new LinkedHashMap<>(fixtures);
        }

        /** The source gains a record. */
        void keep(String contentId, Fixture fixture) {
            fixtures.put(contentId, fixture);
        }

        /** The source no longer has the record. */
        void forget(String contentId) {
            fixtures.remove(contentId);
        }

        @Override
        public String getSourceName() {
            return name;
        }

        @Override
        public String getProviderName() {
            return "STRUCTURED-TEST";
        }

        @Override
        public Collection<String> getSiteNames() {
            return sites;
        }

        @Override
        public DumStructuredSchema schema() {
            return SCHEMA;
        }

        @Override
        public Locale getLocale() {
            return Locale.US;
        }

        @Override
        public List<String> discover() {
            return List.copyOf(fixtures.keySet());
        }

        @Override
        public Optional<DumStructuredRecord> extract(String contentId) {
            if (failing) {
                throw new IllegalStateException("fetch failed for " + contentId);
            }
            Fixture fixture = fixtures.get(contentId);
            if (fixture == null) {
                return Optional.empty();
            }
            DumStructuredRecord.Builder rec = DumStructuredRecord.builder(contentId, SCHEMA);
            rec.set("code", fixture.code(), DumFieldProvenance.css(".code"));
            rec.set("title", fixture.title(), DumFieldProvenance.css("h1"));
            rec.set("workload", fixture.workload(), DumFieldProvenance.css(".workload"));
            return Optional.of(rec.build());
        }
    }

    private static final class CatalogPlugin extends DumStructuredSourcePlugin
            implements DumStructuredSourceProvider {
        private final Map<String, DumStructuredSource> sources = new LinkedHashMap<>();
        private DumSurvivorship survivorship = DumSurvivorship.fieldMerge();

        CatalogPlugin(DumConnectorContext context, DumCanonicalKey canonicalKey,
                FixtureSource... sources) {
            super(context, DumEnrichmentChain.empty(), null, null, null, canonicalKey);
            for (FixtureSource source : sources) {
                this.sources.put(source.getSourceName(), source);
            }
        }

        CatalogPlugin withSurvivorship(DumSurvivorship survivorship) {
            this.survivorship = survivorship;
            return this;
        }

        @Override
        protected DumSurvivorship survivorship() {
            return survivorship;
        }

        @Override
        protected DumStructuredSourceProvider provider() {
            return this;
        }

        @Override
        public String getProviderName() {
            return "STRUCTURED-TEST";
        }

        @Override
        public Collection<String> sourceNames() {
            return sources.keySet();
        }

        @Override
        public Optional<DumStructuredSource> resolve(String sourceName) {
            return Optional.ofNullable(sources.get(sourceName));
        }
    }

    private static final class CapturingContext implements DumConnectorContext {
        private final List<DumJobItemWithSession> items = new ArrayList<>();

        /** The id of every published document, in publish order. */
        List<String> ids() {
            return items.stream().map(i -> String.valueOf(i.turSNJobItem().getAttributes().get("id"))).toList();
        }

        /** The last published document with {@code id}. */
        TurSNJobItem last(String id) {
            return items.stream().map(DumJobItemWithSession::turSNJobItem)
                    .filter(i -> id.equals(i.getAttributes().get("id")))
                    .reduce((first, second) -> second).orElseThrow();
        }

        @Override
        public boolean addJobItem(DumJobItemWithSession dumJobItemWithSession) {
            return items.add(dumJobItemWithSession);
        }

        /** Each finished run, as {@code source:swept} or {@code source:standalone}. */
        private final List<String> finished = new ArrayList<>();

        /** Ids the next swept finish removes, as the real sweep would. */
        private final List<String> toSweep = new ArrayList<>();

        void sweep(String... ids) {
            toSweep.addAll(List.of(ids));
        }

        @Override
        public void finishIndexing(DumConnectorSession session, boolean standalone) {
            finished.add(session.getSource() + (standalone ? ":standalone" : ":swept"));
            if (!standalone) {
                toSweep.forEach(id -> session.deindexed(id, List.of(), Locale.US));
                toSweep.clear();
            }
        }

        @Override
        public List<DumConnectorIndexing> getIndexingItem(String objectId, String source,
                String provider) {
            return List.of();
        }

        @Override
        public List<String> getObjectIdByDependency(String source, String provider,
                List<String> dependenciesObjectIdList) {
            return List.of();
        }
    }
}
