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

package com.viglet.dumont.connector.commons.spi.structured;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.viglet.dumont.connector.commons.DumConnectorContext;
import com.viglet.dumont.connector.commons.DumConnectorSession;
import com.viglet.dumont.connector.commons.domain.DumIndexingSchema;
import com.viglet.dumont.connector.commons.domain.DumJobItemWithSession;
import com.viglet.dumont.connector.commons.plugin.DumConnectorPlugin;
import com.viglet.dumont.connector.commons.spi.structured.coverage.DumContentTypeCoverageRecorder;
import com.viglet.dumont.connector.commons.spi.structured.coverage.DumCoverageHistoryStore;
import com.viglet.dumont.connector.commons.spi.structured.coverage.DumCoverageMonitor;
import com.viglet.dumont.connector.commons.spi.structured.coverage.DumInMemoryCoverageHistoryStore;
import com.viglet.dumont.connector.commons.spi.structured.enrich.DumEnrichmentAnswer;
import com.viglet.dumont.connector.commons.spi.structured.enrich.DumEnrichmentChain;
import com.viglet.dumont.connector.commons.spi.structured.enrich.DumPending;
import com.viglet.dumont.connector.commons.spi.structured.enrich.DumPendingEnrichmentStore;
import com.viglet.dumont.connector.commons.spi.structured.resolve.DumCanonicalKey;
import com.viglet.dumont.connector.commons.spi.structured.resolve.DumInMemoryResolutionIndex;
import com.viglet.dumont.connector.commons.spi.structured.resolve.DumResolutionIndex;
import com.viglet.dumont.connector.commons.spi.structured.resolve.DumResolutionRun;
import com.viglet.dumont.connector.commons.spi.structured.resolve.DumSurvivorship;
import com.viglet.dumont.connector.commons.spi.structured.provenance.DumInMemoryProvenanceHistoryStore;
import com.viglet.dumont.connector.commons.spi.structured.provenance.DumProvenance;
import com.viglet.dumont.connector.commons.spi.structured.provenance.DumProvenanceHistoryStore;
import com.viglet.dumont.connector.commons.spi.structured.provenance.DumProvenanceSnapshot;
import com.viglet.dumont.connector.commons.spi.structured.preview.DumInMemoryPreviewSnapshotStore;
import com.viglet.dumont.connector.commons.spi.structured.preview.DumPreviewSnapshot;
import com.viglet.dumont.connector.commons.spi.structured.preview.DumPreviewSnapshotStore;
import com.viglet.dumont.connector.commons.spi.structured.preview.DumStructuredPreview;
import com.viglet.dumont.connector.commons.spi.structured.preview.DumStructuredPreviewer;
import com.viglet.turing.client.sn.job.TurSNJobAction;
import com.viglet.turing.client.sn.job.TurSNJobAttributeSpec;
import com.viglet.turing.client.sn.job.TurSNJobItem;
import com.viglet.turing.client.sn.manifest.TurSNManifestCustomFacet;
import com.viglet.turing.client.sn.manifest.TurSNManifestCustomSort;
import com.viglet.turing.commons.sn.field.TurSNFieldName;

import lombok.extern.slf4j.Slf4j;

/**
 * Base adapter that turns a {@link DumStructuredSourceProvider} into a {@link DumConnectorPlugin}.
 *
 * <p>
 * It implements the generic indexing loop once — for each configured source it
 * {@link DumStructuredSource#discover() discovers} content ids,
 * {@link DumStructuredSource#extract(String) extracts} each into a typed record, enforces the
 * grounding contract, and publishes a {@link TurSNJobItem} through the shared
 * {@link DumConnectorContext}. Concrete plugins only supply a {@link #provider()}; they never
 * reimplement crawling or the index pipeline.
 *
 * <p>
 * <strong>Enrichment (roadmap D04).</strong> Between extraction and publish each record passes
 * through an optional {@link DumEnrichmentChain} that may derive or normalize fields (canonical
 * taxonomy, region derivation, an LLM-classified label). Enrichment is grounding-safe by
 * construction — contributions are merged through the schema-bound record builder — so the
 * mandatory-field check below runs on the <em>enriched</em> record (a derived field may satisfy a
 * mandatory field), and no enricher can inject an undeclared field or fabricate a value.
 *
 * <p>
 * <strong>Grounding.</strong> Records that miss a mandatory field are skipped (logged), never
 * fabricated. The published attribute map carries only the fields the source actually supplied —
 * {@link DumStructuredRecord} already dropped blanks and empties — so no field reaches the index as
 * {@code ""}. The declared {@link DumStructuredSchema#toAttributeSpecs() schema} travels with every
 * document.
 *
 * <p>
 * <strong>Removals (roadmap D113).</strong> Every session the plugin opens reports each document the
 * connector deindexes under it to {@link DumStructuredSource#deindexed} and to the enrichers, so a
 * source reacts to the sweep's decision instead of re-deriving it.
 *
 * <p>
 * <strong>Cross-source resolution (roadmap D18, D109).</strong> When a {@link DumCanonicalKey} is
 * configured, every {@link #indexAll(String)} run files its records in a {@link DumResolutionIndex}
 * shared by every source of the provider and across runs, and publishes each keyed record as the
 * canonical document its {@link #survivorship()} rule (D110) makes — grounding-safe — from every
 * live member any source has filed. Each
 * source holding a member publishes the document under its own session, so no source's deindex sweep
 * removes a document another source still carries; it leaves the index once no member is live.
 * Because the merge can complete a mandatory field from a second source, the mandatory-field check
 * runs on the <em>merged</em> record. {@link #crawl()} is {@code indexAll} for each source. Without a
 * canonical key the per-source behaviour is unchanged.
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
@Slf4j
public abstract class DumStructuredSourcePlugin implements DumConnectorPlugin {

    protected final DumConnectorContext dumConnectorContext;
    protected final DumEnrichmentChain enrichmentChain;
    protected final DumPreviewSnapshotStore previewSnapshotStore;
    protected final DumCoverageHistoryStore coverageHistoryStore;
    /** Per source, why its current run's sites were not provisioned (D139); one run per source at a time. */
    private final Map<String, List<String>> provisioningWarnings = new java.util.concurrent.ConcurrentHashMap<>();
    protected final DumProvenanceHistoryStore provenanceHistoryStore;
    /** Cross-source canonical key (D18); {@code null} disables resolution (per-source publish). */
    protected final DumCanonicalKey canonicalKey;
    /** Why a run whose discovery was cut short stopped (D96, D115). */
    private static final String DISCOVERY_STOPPED = "discovery stopped before the end of the source";
    /** Why a complete run that listed nothing kept the index (D377). */
    static final String NOTHING_LISTED = "the source listed no records, so the sweep was skipped and the"
            + " documents of the last run were kept; delete the source to clear them";
    /** The canonical-id index every run consults (D109); {@code null} without a canonical key. */
    protected final DumResolutionIndex resolutionIndex;

    protected DumStructuredSourcePlugin(DumConnectorContext dumConnectorContext) {
        this(dumConnectorContext, DumEnrichmentChain.empty(), new DumInMemoryPreviewSnapshotStore(),
                new DumInMemoryCoverageHistoryStore());
    }

    protected DumStructuredSourcePlugin(DumConnectorContext dumConnectorContext,
            DumEnrichmentChain enrichmentChain) {
        this(dumConnectorContext, enrichmentChain, new DumInMemoryPreviewSnapshotStore(),
                new DumInMemoryCoverageHistoryStore());
    }

    protected DumStructuredSourcePlugin(DumConnectorContext dumConnectorContext,
            DumEnrichmentChain enrichmentChain, DumPreviewSnapshotStore previewSnapshotStore) {
        this(dumConnectorContext, enrichmentChain, previewSnapshotStore,
                new DumInMemoryCoverageHistoryStore());
    }

    protected DumStructuredSourcePlugin(DumConnectorContext dumConnectorContext,
            DumEnrichmentChain enrichmentChain, DumPreviewSnapshotStore previewSnapshotStore,
            DumCoverageHistoryStore coverageHistoryStore) {
        this(dumConnectorContext, enrichmentChain, previewSnapshotStore, coverageHistoryStore,
                new DumInMemoryProvenanceHistoryStore());
    }

    protected DumStructuredSourcePlugin(DumConnectorContext dumConnectorContext,
            DumEnrichmentChain enrichmentChain, DumPreviewSnapshotStore previewSnapshotStore,
            DumCoverageHistoryStore coverageHistoryStore,
            DumProvenanceHistoryStore provenanceHistoryStore) {
        this(dumConnectorContext, enrichmentChain, previewSnapshotStore, coverageHistoryStore,
                provenanceHistoryStore, null);
    }

    protected DumStructuredSourcePlugin(DumConnectorContext dumConnectorContext,
            DumEnrichmentChain enrichmentChain, DumPreviewSnapshotStore previewSnapshotStore,
            DumCoverageHistoryStore coverageHistoryStore,
            DumProvenanceHistoryStore provenanceHistoryStore, DumCanonicalKey canonicalKey) {
        this(dumConnectorContext, enrichmentChain, previewSnapshotStore, coverageHistoryStore,
                provenanceHistoryStore, canonicalKey, null);
    }

    /**
     * @param resolutionIndex the canonical-id index (D109); {@code null} keeps one in memory when a
     *                        canonical key is given
     */
    protected DumStructuredSourcePlugin(DumConnectorContext dumConnectorContext,
            DumEnrichmentChain enrichmentChain, DumPreviewSnapshotStore previewSnapshotStore,
            DumCoverageHistoryStore coverageHistoryStore,
            DumProvenanceHistoryStore provenanceHistoryStore, DumCanonicalKey canonicalKey,
            DumResolutionIndex resolutionIndex) {
        this.dumConnectorContext = dumConnectorContext;
        this.enrichmentChain = withContextStore(dumConnectorContext,
                enrichmentChain != null ? enrichmentChain : DumEnrichmentChain.empty());
        this.previewSnapshotStore = previewSnapshotStore != null ? previewSnapshotStore
                : new DumInMemoryPreviewSnapshotStore();
        this.coverageHistoryStore = coverageHistoryStore != null ? coverageHistoryStore
                : new DumInMemoryCoverageHistoryStore();
        this.provenanceHistoryStore = provenanceHistoryStore != null ? provenanceHistoryStore
                : new DumInMemoryProvenanceHistoryStore();
        this.canonicalKey = canonicalKey;
        if (canonicalKey == null) {
            this.resolutionIndex = null;
        } else {
            this.resolutionIndex = resolutionIndex != null ? resolutionIndex : new DumInMemoryResolutionIndex();
        }
    }

    /**
     * {@code chain}, waiting in the context's pending store (D358) when it has enrichers, no store of
     * its own, and the context offers one.
     */
    private static DumEnrichmentChain withContextStore(DumConnectorContext context, DumEnrichmentChain chain) {
        if (context == null || chain.isEmpty() || chain.hasPendingStore()) {
            return chain;
        }
        DumPendingEnrichmentStore store = context.pendingEnrichmentStore();
        return store == null ? chain : chain.withPendingStore(store);
    }

    /** The provider that resolves this plugin's configured structured sources. */
    protected abstract DumStructuredSourceProvider provider();

    /**
     * Degree of bounded-concurrency extraction used by {@link #indexAll(String)} (roadmap
     * <strong>D31</strong>). The default {@code 1} extracts sequentially — every adapter is unchanged.
     * An HTTP-heavy adapter (AEM, where {@code extract(id)} is one {@code infinity.json} fetch)
     * overrides this so extraction runs on a bounded pool; the publish + coverage/provenance capture
     * stays serial, so the speed-up is grounding/coverage-neutral. See {@link DumBoundedExtraction}.
     */
    protected int extractionConcurrency() {
        return 1;
    }

    /**
     * Per-extract wall-clock bound in milliseconds used by {@link #indexAll(String)} (roadmap
     * <strong>D34</strong>). The default {@code 0} disables it — no extraction is ever cancelled for
     * time, exactly as before. An HTTP-heavy adapter (AEM) overrides this so a single hung
     * {@code infinity.json} fetch past the HTTP client's own timeout cannot stall the whole run: the
     * overrun is cancelled and counted as a failed extraction. See {@link DumBoundedExtraction}.
     */
    protected long extractionTimeoutMs() {
        return 0L;
    }

    /**
     * Per-enricher wall-clock bound in milliseconds (roadmap <strong>D370</strong>). The default
     * {@code 0} disables it. With a bound, an enricher call that overruns is cancelled, its
     * contributions for that record are dropped, and the run record notes how many calls did.
     * Enrichment runs on the extraction workers, outside {@link #extractionTimeoutMs()}.
     */
    protected long enrichmentTimeoutMs() {
        return 0L;
    }

    /**
     * How long a record of {@code source} may wait on an asynchronous enricher (roadmap
     * <strong>D358</strong>) before it is published without that enricher's contributions. The
     * default is the context's ({@code dumont.enrichment.pending-limit} in the connector); a
     * {@code null} holds it until the answer arrives, its previous document kept alive.
     */
    protected Duration pendingLimit(DumStructuredSource source) {
        return dumConnectorContext == null ? null : dumConnectorContext.pendingEnrichmentLimit();
    }

    /**
     * Failure-wave threshold (roadmap <strong>D34</strong>): when the fraction of <em>failed</em>
     * extractions over an otherwise-complete run reaches this ratio, the run finishes
     * <em>standalone</em> (no deindex) so a transient outage that dropped many ids keeps the prior
     * index instead of mass-deindexing what it could not re-fetch. The default {@code 0.5} guards
     * only a genuine collapse; {@code <= 0} disables the guard. Generalises D09 / D33 from the
     * zero-yield and interrupted cases to a partial collapse.
     */
    protected double failureRatioThreshold() {
        return 0.5;
    }

    /**
     * Whether {@code outcome} represents a failure wave (roadmap <strong>D34</strong>) that should
     * finish the run standalone: the guard is enabled ({@link #failureRatioThreshold()} {@code > 0}),
     * at least one extraction failed, and the failure ratio met the threshold.
     */
    protected boolean isFailureWave(DumExtractionOutcome outcome) {
        double threshold = failureRatioThreshold();
        return threshold > 0 && outcome.failed() > 0 && outcome.failureRatio() >= threshold;
    }

    /**
     * The percentage-point drop in a field's coverage, from the last complete run to this one, that
     * raises a warning on this run (roadmap <strong>D130</strong>): the sign of a layout or mapping
     * break. Defaults to {@link DumCoverageMonitor#DEFAULT_DROP_THRESHOLD}; {@code <= 0} disables it.
     */
    protected int coverageDriftThreshold() {
        return DumCoverageMonitor.DEFAULT_DROP_THRESHOLD;
    }

    /** Human-readable reason for a failure-wave standalone finish (roadmap <strong>D34</strong>). */
    protected String failureWaveReason(DumExtractionOutcome outcome) {
        return "failure wave — %d of %d extractions failed (%.0f%% ≥ threshold %.0f%%)".formatted(
                outcome.failed(), outcome.processed(), outcome.failureRatio() * 100,
                failureRatioThreshold() * 100);
    }

    @Override
    public String getProviderName() {
        return provider().getProviderName();
    }

    @Override
    public boolean ownsSource(String source) {
        return provider().resolve(source).isPresent();
    }

    /**
     * Every source in turn, each isolated (D129): what a source throws outside its extraction loop
     * (a failing finish, its resolution) ends that source's run, not the crawl.
     */
    @Override
    public void crawl() {
        for (String source : provider().sourceNames()) {
            try {
                indexAll(source);
            } catch (RuntimeException e) {
                log.error("Crawl of structured source '{}' failed; continuing with the next source",
                        source, e);
            }
        }
    }

    /** Every source this plugin serves, so the scheduler runs each under its run lock (D128). */
    @Override
    public Collection<String> scheduledSources() {
        return provider().sourceNames();
    }

    /**
     * How the live members of a canonical id become its document (roadmap <strong>D110</strong>). The
     * default is {@link DumSurvivorship#fieldMerge()}, the D18 rule; a provider that must keep one
     * partner's record whole overrides it with {@link DumSurvivorship#wholeRecord}.
     */
    protected DumSurvivorship survivorship() {
        return DumSurvivorship.fieldMerge();
    }

    /** A run of {@code source} against the resolution index, or {@code null} without a canonical key. */
    private DumResolutionRun resolutionRun(DumStructuredSource source) {
        return canonicalKey == null ? null
                : new DumResolutionRun(canonicalKey, resolutionIndex, source, survivorship());
    }

    /** {@code rec} as it publishes: its canonical document when resolution is on (D109). */
    private static DumStructuredRecord resolved(DumResolutionRun resolution, DumStructuredRecord rec) {
        return resolution == null ? rec : resolution.resolve(rec);
    }

    /**
     * D104: ids the source reports unchanged and still present stay alive without an extract, so
     * whichever finish follows does not deindex them. A resolved record stays alive under its
     * canonical id (D109).
     */
    /**
     * Keeps alive the documents of the records still waiting on an asynchronous enricher (roadmap
     * D358), as D104 keeps unchanged ids: what they published before stays until the answer arrives.
     */
    private void keepPendingAlive(DumStructuredSource structuredSource, DumConnectorSession session,
            DumResolutionRun resolution, Collection<String> pending) {
        if (pending.isEmpty()) {
            return;
        }
        Collection<String> ids = resolution != null ? resolution.documentIds(pending) : pending;
        int kept = dumConnectorContext.keepAlive(session, ids);
        log.debug("Structured source '{}' kept {} pending id(s) alive", structuredSource.getSourceName(), kept);
    }

    private int keepUnchangedAlive(DumStructuredSource structuredSource, DumConnectorSession session,
            DumResolutionRun resolution) {
        Collection<String> unchanged = structuredSource.unchangedIds();
        if (resolution != null) {
            unchanged = resolution.documentIds(unchanged);
        }
        if (!unchanged.isEmpty()) {
            int kept = dumConnectorContext.keepAlive(session, unchanged);
            log.debug("Structured source '{}' kept {} unchanged id(s) alive",
                    structuredSource.getSourceName(), kept);
        }
        return unchanged.size();
    }

    /**
     * Whether a complete run saw nothing at all while the last complete run indexed documents
     * (roadmap D377): no id discovered, none reported unchanged, none waiting on an enricher. A
     * source whose listing is briefly empty, such as an OAI-PMH repository rebuilding its index,
     * would otherwise sweep every document it ever indexed. A source that is really empty is
     * cleared by deleting it.
     */
    private boolean listedNothingAfterDocuments(String source, DumExtractionOutcome outcome, int unchanged,
            List<String> pending) {
        return outcome.discovered() == 0 && unchanged == 0 && pending.isEmpty()
                && coverageHistoryStore.latest(source).map(s -> s.documentCount() > 0).orElse(false);
    }

    /**
     * A run that saw the whole source (D109): hold the members it no longer has, and keep publishing
     * the canonical documents another source still has a live member of, so this source's sweep does
     * not delete them.
     */
    private void publishHeld(DumStructuredSource structuredSource, DumConnectorSession session,
            DumResolutionRun resolution, DumPreviewSnapshot.Builder snapshot,
            DumProvenanceSnapshot.Builder provenance, DumContentTypeCoverageRecorder byType) {
        if (resolution != null) {
            resolution.closeComplete().forEach(held -> publish(structuredSource, held, session,
                    snapshot, provenance, byType));
        }
    }

    @Override
    public void indexAll(String source) {
        provider().resolve(source).ifPresentOrElse(structuredSource -> {
            DumRunEnd end = run(structuredSource, source);
            // D115: the source hears how the run ended once it has finished, on every path.
            try {
                structuredSource.onRunEnd(end);
            } catch (RuntimeException e) {
                log.warn("Structured source '{}' failed to end its run: {}", source, e.getMessage());
            }
        }, () -> {
            log.error("Structured source '{}' not found", source);
            // D132: no session will finish this run, so it ends here.
            dumConnectorContext.endRunWithoutSession(source);
        });
    }

    /** One full run of {@code structuredSource}, finished on whichever path it takes. */
    private DumRunEnd run(DumStructuredSource structuredSource, String source) {
        // Declare the schema before the first document (D63): the backend creates the fields as
        // declared instead of inferring each one from whichever value arrives first.
        provisionSchema(structuredSource);
        // D341: an item the ledger holds as sent but the index lost is sent again, not skipped —
        // and an incremental source lists everything, or it would never list that item again.
        // D382: asked by the source_apps value its documents carry, or the index holds none of them.
        String sourceApps = sourceApps(structuredSource);
        if (dumConnectorContext.forgetUnindexed(source, structuredSource.getProviderName(),
                structuredSource.getSiteNames(), sourceApps == null ? source : sourceApps)) {
            structuredSource.listEverything();
        }
        // Cross-source resolution (D109): each keyed record publishes as its canonical document.
        DumResolutionRun resolution = resolutionRun(structuredSource);
        DumConnectorSession session = newSession(structuredSource, resolution);
        // Capture a fingerprint of every published document so a later dry-run preview (D14) can
        // diff against the last full index. Only indexAll captures it — a partial indexById run
        // would otherwise mark the rest of the catalog as removed.
        DumPreviewSnapshot.Builder snapshot = DumPreviewSnapshot.builder(structuredSource.schema());
        // Per-field provenance of this run (D16), accumulated alongside the fingerprint so a later
        // run can answer "when was each field last seen" — no extra pass over the source.
        DumProvenanceSnapshot.Builder provenance =
                DumProvenanceSnapshot.builder(structuredSource.schema());
        // Per content-type coverage/provenance (D25): a typed source buckets each record by its
        // resolved content type so drift reads per type, additively to the source-level series.
        DumContentTypeCoverageRecorder byType = new DumContentTypeCoverageRecorder();
        // Bounded-concurrency extraction (roadmap D31): extract(id) may run on a small pool while
        // the consumer below — publish + snapshot/coverage/provenance capture — stays serial on
        // this thread, so capture remains single-threaded and order-independent. Default
        // extractionConcurrency() == 1 keeps every adapter sequential. Enrichment runs on the
        // extraction worker (D370), so a slow enricher is paid per thread, not per record.
        DumExtractionOutcome outcome;
        long enrichmentTimeout = enrichmentTimeoutMs();
        Duration pendingLimit = pendingLimit(structuredSource);
        // D358: a record waiting on an asynchronous enricher is held back, its last document kept.
        List<String> pending = new ArrayList<>();
        try {
            outcome = DumBoundedExtraction.extractEach(structuredSource, structuredSource.discover(),
                    extractionConcurrency(), extractionTimeoutMs(),
                    rec -> enrichmentChain.apply(structuredSource, rec, enrichmentTimeout, pendingLimit),
                    rec -> {
                        if (DumPending.isPending(rec)) {
                            pending.add(rec.id());
                        } else {
                            publish(structuredSource, resolved(resolution, rec), session, snapshot,
                                    provenance, byType);
                        }
                    });
        } catch (RuntimeException e) {
            // An exception escaped the extraction loop — finish standalone (D33) so the
            // destructive deindex sweep is skipped and the prior index survives.
            finishPartialRunStandalone(session, source, "aborted by an exception", e,
                    runNotes(structuredSource), runWarnings(structuredSource));
            return DumRunEnd.stopped("aborted by an exception");
        }
        // D104: ids the source reports unchanged and still present stay alive without an
        // extract, so whichever finish follows does not deindex them.
        int unchanged = keepUnchangedAlive(structuredSource, session, resolution);
        keepPendingAlive(structuredSource, session, resolution, pending);
        // D114: what the source found gone leaves now, whichever way the run ends below.
        int gone = deindexNow(structuredSource, session, resolution, structuredSource.goneIds());
        if (gone > 0) {
            log.info("Structured source '{}' deindexed {} id(s) it found gone", source, gone);
        }
        if (!outcome.completed()) {
            // The run was interrupted before visiting every discovered id; finishing
            // non-standalone would treat the rest of the catalog as removed (D33).
            String interrupted = "interrupted after %d of %d ids".formatted(outcome.processed(),
                    outcome.discovered());
            finishPartialRunStandalone(session, source, interrupted, null, runNotes(structuredSource), runWarnings(structuredSource));
            return DumRunEnd.stopped(interrupted);
        }
        if (structuredSource.incremental()) {
            return finishIncrementalRun(structuredSource, session, source, outcome, resolution);
        }
        if (!structuredSource.discoveryComplete()) {
            // Discovery itself stopped short (a call budget, a page cap, a failed page), so the
            // ids it never listed are not removals; finishing non-standalone would deindex them.
            finishPartialRunStandalone(session, source, DISCOVERY_STOPPED, null, runNotes(structuredSource), runWarnings(structuredSource));
            return DumRunEnd.stopped(DISCOVERY_STOPPED);
        }
        if (isFailureWave(outcome)) {
            // A wave of extraction failures (e.g. a network blip) would otherwise deindex every id
            // it could not re-fetch; finish standalone so the prior index survives (D34).
            finishPartialRunStandalone(session, source, failureWaveReason(outcome), null,
                    runNotes(structuredSource), runWarnings(structuredSource));
            return DumRunEnd.stopped(failureWaveReason(outcome));
        }
        if (listedNothingAfterDocuments(source, outcome, unchanged, pending)) {
            finishPartialRunStandalone(session, source, NOTHING_LISTED, null,
                    runNotes(structuredSource), runWarnings(structuredSource));
            return DumRunEnd.stopped(NOTHING_LISTED);
        }
        publishHeld(structuredSource, session, resolution, snapshot, provenance, byType);
        // A complete run can still have something to say (D96) or warn of (D130); with neither it
        // records nothing.
        List<String> notes = runNotes(structuredSource);
        // Per-field coverage of this run, derived from the same fingerprint as the baseline, no extra
        // pass over the source. Taken before the outcome is recorded, so a drift from the last run
        // warns on this one (D130) instead of waiting for someone to ask (D15).
        DumPreviewSnapshot baseline = snapshot.build();
        var coverage = DumCoverageMonitor.coverage(structuredSource.schema(), baseline);
        List<String> warnings = runWarnings(structuredSource);
        warnings.addAll(DumCoverageMonitor.driftWarnings(coverageHistoryStore.latest(source).orElse(null),
                source, baseline.documents().size(), coverage, coverageDriftThreshold()));
        if (!notes.isEmpty() || !warnings.isEmpty()) {
            dumConnectorContext.recordRunOutcome(session, false, notes, warnings);
        }
        dumConnectorContext.finishIndexing(session, false);
        previewSnapshotStore.save(source, baseline);
        // Appended to the source's history so the next run is checked against this one.
        coverageHistoryStore.recordSnapshot(source, baseline.documents().size(), coverage);
        provenanceHistoryStore.recordSnapshot(source, provenance.documentCount(), provenance.fields());
        byType.flush(source, coverageHistoryStore, provenanceHistoryStore);
        return DumRunEnd.complete();
    }

    /**
     * Declares the source's schema to the indexing backend, once per site it publishes to, before
     * any document of this run (roadmap <strong>D63</strong>).
     *
     * <p>
     * The fields are the same {@code TurSNJobAttributeSpec}s attached to every published document,
     * so there is no second schema to keep in step. Called from {@link #indexAll(String)} only: that
     * is the run that establishes a source in the index, and the declaration is what the
     * partial-run paths ({@link #finishPartialRunStandalone}) are protecting. A per-id
     * {@link #indexById} call deliberately does not provision — it is a single-document update
     * against a site a full run already declared, and a schema change belongs to a full run.
     *
     * <p>
     * A source publishing to no site (no site names configured) has nothing to declare.
     *
     * <p>
     * A site the backend did not provision does not stop the run, but it is not a clean run either
     * (D139): each refusal becomes one of this run's warnings, beside the source's own.
     */
    private void provisionSchema(DumStructuredSource structuredSource) {
        List<TurSNJobAttributeSpec> fields = structuredSource.schema().toAttributeSpecs();
        List<TurSNManifestCustomFacet> customFacets = structuredSource.schema().customFacets();
        List<TurSNManifestCustomSort> customSorts = structuredSource.schema().customSorts();
        List<String> refused = new ArrayList<>();
        for (String siteName : structuredSource.getSiteNames()) {
            dumConnectorContext.provisionSchema(new DumIndexingSchema(siteName,
                    structuredSource.getLocale(), fields, customFacets, customSorts))
                    .ifPresent(refused::add);
        }
        provisioningWarnings.put(structuredSource.getSourceName(), List.copyOf(refused));
    }

    /** The warnings this run records: the source's own, then any provisioning refusal (D130, D139). */
    private List<String> runWarnings(DumStructuredSource structuredSource) {
        List<String> warnings = new ArrayList<>(structuredSource.runWarnings());
        warnings.addAll(provisioningWarnings.getOrDefault(structuredSource.getSourceName(), List.of()));
        return warnings;
    }

    /**
     * Finish a partial / interrupted {@code indexAll} run safely (roadmap <strong>D33</strong>):
     * close the session <em>standalone</em> so {@link DumConnectorContext#finishIndexing} skips the
     * tracking-driven deindex sweep, and the previously indexed documents survive instead of every
     * not-yet-extracted id being treated as removed and wiped. Generalises D09's zero-yield safe-run
     * to the partial / aborted structured path. The run-end baseline/coverage/provenance capture is
     * deliberately not performed by the caller — a partial run must never overwrite the last full
     * index's baseline.
     *
     * @param cause the exception that aborted the run, or {@code null} for a clean interrupt
     */
    /**
     * The notes a run records (D96): the source's own, then each enricher's end-of-run summary
     * (D100). Called once per run, on whichever path ends it, since ending the enrichers' run
     * also resets their per-run state.
     */
    private List<String> runNotes(DumStructuredSource structuredSource) {
        List<String> notes = new ArrayList<>(structuredSource.runNotes());
        notes.addAll(enrichmentChain.runEnd(structuredSource));
        int waiting = enrichmentChain.takePending(structuredSource);
        if (waiting > 0) {
            notes.add("%d record(s) wait for an asynchronous enricher and are published when it answers"
                    .formatted(waiting));
        }
        int expiredWaits = enrichmentChain.takeExpired(structuredSource);
        if (expiredWaits > 0) {
            notes.add("%d record(s) published without an asynchronous enricher that gave no answer within %s"
                    .formatted(expiredWaits, pendingLimit(structuredSource)));
        }
        int timedOut = enrichmentChain.takeTimeouts(structuredSource);
        if (timedOut > 0) {
            notes.add("%d enricher call(s) took longer than %d ms; their contributions were dropped"
                    .formatted(timedOut, enrichmentTimeoutMs()));
        }
        return notes;
    }

    private DumRunEnd finishIncrementalRun(DumStructuredSource structuredSource, DumConnectorSession session,
            String source, DumExtractionOutcome outcome, DumResolutionRun resolution) {
        // An incremental source (D92) never sweeps: no run is expected to reach every item, so what a
        // run missed is not a removal. Items leave by expiry instead — unless this run was a failure
        // wave, which says nothing about what is gone.
        if (isFailureWave(outcome)) {
            finishPartialRunStandalone(session, source, failureWaveReason(outcome), null,
                    runNotes(structuredSource), runWarnings(structuredSource));
            return DumRunEnd.stopped(failureWaveReason(outcome));
        }
        List<String> notes = new ArrayList<>(runNotes(structuredSource));
        int queued = deindexNow(structuredSource, session, resolution, structuredSource.expiredIds());
        if (queued > 0) {
            log.info("Incremental source '{}' deindexed {} expired id(s)", source, queued);
            notes.add("%d expired record(s) deindexed".formatted(queued));
        }
        // An incremental run that stopped early is partial, but it is not a failure (D96).
        boolean partial = !structuredSource.discoveryComplete();
        dumConnectorContext.recordRunOutcome(session, partial, notes, runWarnings(structuredSource));
        dumConnectorContext.finishIndexing(session, true);
        return new DumRunEnd(partial, false, partial ? DISCOVERY_STOPPED : null);
    }

    /**
     * Deindex {@code ids} under {@code session} now: an incremental run's expired ids (D92) or what a
     * source found gone (D114). Under resolution a member leaves its canonical document only once no
     * member of it is live (D109); until then the document is published again without it.
     *
     * @return how many delete jobs were queued
     */
    private int deindexNow(DumStructuredSource structuredSource, DumConnectorSession session,
            DumResolutionRun resolution, Collection<String> ids) {
        if (ids.isEmpty()) {
            return 0;
        }
        Collection<String> deindex = ids;
        if (resolution != null) {
            DumResolutionRun.Expiry expiry = resolution.expire(ids);
            expiry.republish().forEach(kept -> publish(structuredSource, kept, session, null, null, null));
            deindex = expiry.deindex();
        }
        return deindex.isEmpty() ? 0
                : dumConnectorContext.deIndexById(session, deindex, List.copyOf(structuredSource.getSiteNames()));
    }

    protected void finishPartialRunStandalone(DumConnectorSession session, String source,
            String reason, RuntimeException cause) {
        finishPartialRunStandalone(session, source, reason, cause, List.of());
    }

    /**
     * {@link #finishPartialRunStandalone(DumConnectorSession, String, String, RuntimeException)},
     * with the source's own notes recorded after the reason (roadmap D96), so the run record says
     * both that the run stopped and what the source knows about why.
     *
     * <p>
     * The cause is logged before the finish path runs and recorded as the note after the reason
     * (D126): when finishing itself fails, that failure is logged on its own and carries the cause
     * as suppressed, so it never hides what stopped the run.
     */
    protected void finishPartialRunStandalone(DumConnectorSession session, String source,
            String reason, RuntimeException cause, List<String> sourceNotes) {
        finishPartialRunStandalone(session, source, reason, cause, sourceNotes, List.of());
    }

    /**
     * {@link #finishPartialRunStandalone(DumConnectorSession, String, String, RuntimeException, List)}
     * with the source's warnings (D130), recorded beside the notes so a partial run that also warned
     * says both.
     */
    protected void finishPartialRunStandalone(DumConnectorSession session, String source,
            String reason, RuntimeException cause, List<String> sourceNotes, List<String> warnings) {
        List<String> notes = new ArrayList<>();
        notes.add(reason);
        if (cause != null) {
            log.error("Structured indexAll for source '{}' did not complete ({}) — finishing standalone, "
                    + "previously indexed documents preserved (no deindex)", source, reason, cause);
            notes.add(causeNote(cause));
        } else {
            log.warn("Structured indexAll for source '{}' did not complete ({}) — finishing standalone, "
                    + "previously indexed documents preserved (no deindex)", source, reason);
        }
        notes.addAll(sourceNotes);
        try {
            dumConnectorContext.recordRunOutcome(session, true, notes, warnings);
            dumConnectorContext.finishIndexing(session, true);
        } catch (RuntimeException finishFailure) {
            log.error("Finishing the partial run of source '{}' failed as well", source, finishFailure);
            if (cause != null) {
                finishFailure.addSuppressed(cause);
            }
            throw finishFailure;
        }
    }

    /** The run-record note naming what aborted a run: its class and message (D126). */
    static String causeNote(Throwable cause) {
        String message = cause.getMessage();
        return "cause: " + cause.getClass().getSimpleName()
                + (message == null || message.isBlank() ? "" : ": " + message);
    }

    @Override
    public void indexById(String source, List<String> contentId) {
        provider().resolve(source).ifPresentOrElse(structuredSource -> {
            DumResolutionRun resolution = resolutionRun(structuredSource);
            DumConnectorSession session = newSession(structuredSource, resolution);
            contentId.forEach(id -> structuredSource.extract(id)
                    .map(rec -> enrichmentChain.apply(structuredSource, rec, enrichmentTimeoutMs(),
                            pendingLimit(structuredSource)))
                    .ifPresentOrElse(rec -> {
                        // D358: still waiting, so the document it published before stays as it is.
                        if (!DumPending.isPending(rec)) {
                            publish(structuredSource, resolved(resolution, rec), session, null, null, null);
                        }
                    }, () -> log.warn("No record extracted for id '{}' in source '{}'", id, source)));
            // Read so these are not reported by the next full run's record (D358, D370).
            enrichmentChain.takeTimeouts(structuredSource);
            enrichmentChain.takePending(structuredSource);
            enrichmentChain.takeExpired(structuredSource);
            dumConnectorContext.finishIndexing(session, true);
        }, () -> log.error("Structured source '{}' not found", source));
    }

    /**
     * Stores the answer of an asynchronous enricher's service for one record (roadmap
     * <strong>D358</strong>), without re-indexing it: the caller does, on whatever thread it chooses.
     * The answer is refused when it names a field the source's schema does not declare, and dropped
     * when nothing waits on it any more: the source is gone, the record left the index, the wait
     * was closed or it is older than {@link #pendingLimit}.
     */
    public DumEnrichmentAnswer answerEnrichment(String source, String recordId, String enricher,
            String correlationId, Map<String, Object> contributions) {
        Optional<DumStructuredSource> resolved = provider().resolve(source);
        if (resolved.isEmpty()) {
            log.info("Dropped the answer of enricher '{}' for '{}': source '{}' is gone", enricher, recordId,
                    source);
            return DumEnrichmentAnswer.gone();
        }
        DumStructuredSource structuredSource = resolved.get();
        Map<String, Object> answer = contributions == null ? Map.of() : contributions;
        List<String> undeclared = answer.keySet().stream()
                .filter(field -> !structuredSource.schema().hasField(field)).sorted().toList();
        if (!undeclared.isEmpty()) {
            return DumEnrichmentAnswer.undeclared(undeclared);
        }
        Optional<DumPendingEnrichmentStore.Entry> waiting = enrichmentChain
                .waiting(structuredSource, recordId, enricher)
                .filter(entry -> entry.correlationId().equals(correlationId));
        Duration limit = pendingLimit(structuredSource);
        boolean late = waiting.isPresent() && limit != null
                && waiting.get().since().plus(limit).isBefore(Instant.now());
        if (waiting.isEmpty() || late
                || !enrichmentChain.answer(structuredSource, recordId, enricher, correlationId, answer)) {
            log.info("Dropped the answer of enricher '{}' for '{}' in source '{}': nothing waits on it{}",
                    enricher, recordId, source, late ? " any more, its limit passed" : "");
            return DumEnrichmentAnswer.gone();
        }
        return DumEnrichmentAnswer.accepted();
    }

    /**
     * The answer of an asynchronous enricher's service for one record (roadmap <strong>D358</strong>):
     * stores the contributions ({@link #answerEnrichment}) and re-indexes the record, whose enrichment
     * pass then merges them in place of a new call. Returns {@code false}, changing nothing, when the
     * answer was refused or dropped.
     */
    public boolean completeEnrichment(String source, String recordId, String enricher, String correlationId,
            Map<String, Object> contributions) {
        if (answerEnrichment(source, recordId, enricher, correlationId, contributions)
                .status() != DumEnrichmentAnswer.Status.ACCEPTED) {
            return false;
        }
        indexById(source, List.of(recordId));
        return true;
    }

    /**
     * Dry-run preview (roadmap <strong>D14</strong>): extract a bounded sample of {@code sampleSize}
     * records, validate them against the declared schema, and diff them against the last indexed
     * baseline — <strong>writing nothing</strong>. Returns {@code null} when the source is unknown.
     */
    public DumStructuredPreview preview(String source, int sampleSize) {
        return provider().resolve(source)
                .map(structuredSource -> DumStructuredPreviewer.preview(structuredSource, sampleSize,
                        enrichmentChain,
                        previewSnapshotStore.load(source).orElseGet(DumPreviewSnapshot::empty)))
                .orElse(null);
    }

    @Override
    public List<String> discoverContentIds(String source) {
        return provider().resolve(source)
                .map(DumStructuredSource::discover)
                .orElseGet(List::of);
    }

    @Override
    public Locale resolveLocale(String source, String objectId) {
        return provider().resolve(source)
                .map(DumStructuredSource::getLocale)
                .orElse(null);
    }

    private void publish(DumStructuredSource source, DumStructuredRecord rec,
            DumConnectorSession session, DumPreviewSnapshot.Builder snapshot,
            DumProvenanceSnapshot.Builder provenance, DumContentTypeCoverageRecorder byType) {
        List<String> missing = rec.missingMandatoryFields();
        if (!missing.isEmpty()) {
            log.warn("Skipping record '{}' in source '{}' — missing mandatory field(s): {}",
                    rec.id(), source.getSourceName(), missing);
            return;
        }
        TurSNJobItem item = toJobItem(source, rec);
        // D127: the reindex strategy compares checksums, so an item must carry one. A plugin that
        // stamps its own (AEM's delta date) keeps it; otherwise it is the hash of what is published,
        // taken after toJobItem so a subclass's added attributes count too.
        if (item.getChecksum() == null) {
            item.setChecksum(DumJobItemChecksum.of(item));
        }
        dumConnectorContext.addJobItem(new DumJobItemWithSession(item, session, Set.of(), false));
        if (snapshot != null) {
            snapshot.add(rec.id(), rec.values());
        }
        if (provenance != null) {
            provenance.add(rec.values(), rec.provenance());
        }
        if (byType != null) {
            byType.add(rec);
        }
    }

    /**
     * Build the {@link TurSNJobItem} for a record: grounded attributes (plus the record id under the
     * standard {@code id} field) and the declared schema specs. When the record carries field-level
     * provenance (roadmap D16), a compact reserved {@code dum_provenance} attribute + spec are added
     * so the search/RAG side can cite and audit where each attribute came from. The
     * {@link #sourceApps} value is stamped unless the record maps one itself (D382). Subclasses may
     * override to add provider-specific attributes.
     */
    protected TurSNJobItem toJobItem(DumStructuredSource source, DumStructuredRecord rec) {
        Map<String, Object> attributes = new HashMap<>(rec.values());
        attributes.putIfAbsent(TurSNFieldName.ID, rec.id());
        String sourceApps = sourceApps(source);
        if (sourceApps != null) {
            attributes.putIfAbsent(TurSNFieldName.SOURCE_APPS, sourceApps);
        }
        projectEmbeddingFields(source.schema(), attributes);
        List<TurSNJobAttributeSpec> specs = new ArrayList<>(source.schema().toAttributeSpecs());
        DumProvenance.contribute(source.getSourceName(), rec, attributes, specs);
        return new TurSNJobItem(TurSNJobAction.CREATE,
                new ArrayList<>(source.getSiteNames()),
                source.getLocale(),
                attributes,
                specs);
    }

    /**
     * The {@code source_apps} value this plugin publishes {@code source}'s documents under (roadmap
     * <strong>D382</strong>), and the one a full run asks the index's inventory by: one value for
     * both, or the inventory finds none of the documents and every run sends everything again. The
     * source name by default. A plugin whose documents already carry another value (facets, fold
     * order and merged providers read it) returns that value; {@code null} stamps nothing, for a
     * plugin whose runs never ask the inventory.
     */
    protected String sourceApps(DumStructuredSource source) {
        return source.getSourceName();
    }

    /**
     * Roadmap <strong>D17</strong>: project fields that declare an {@link DumEmbeddingRole} onto the
     * canonical Turing keys ({@code title}/{@code abstract}/{@code text}) that the RAG partitioner
     * reads, so a source whose semantic content lives under custom field names still embeds well at
     * Turing's index time. The canonical keys are core SN fields, so no extra attribute spec is
     * needed — only the value is projected.
     *
     * <p>
     * Grounding-safe by construction: only a present value is copied ({@code record.values()} has
     * already dropped blanks); an explicitly-supplied canonical key always wins ({@code putIfAbsent});
     * and when the schema declares the canonical field itself the mapping is 1:1, so projection is
     * skipped. The source field is kept as-is for display/facets — nothing is renamed or fabricated.
     * If two fields claim the same role, the first declared wins. The contract is documented in
     * {@code docs/EMBEDDING_PARTITION_CONTRACT.md}.
     */
    private static void projectEmbeddingFields(DumStructuredSchema schema,
            Map<String, Object> attributes) {
        for (DumStructuredField field : schema.fields()) {
            DumEmbeddingRole role = field.embeddingRole();
            if (!role.projects()) {
                continue;
            }
            String target = role.targetAttribute().orElseThrow();
            if (schema.hasField(target)) {
                continue;
            }
            Object value = attributes.get(field.name());
            if (value != null) {
                attributes.putIfAbsent(target, value);
            }
        }
    }

    /**
     * A session for one run of {@code source}. Each document the connector deindexes under it is
     * reported to the source and to the enrichers (roadmap <strong>D113</strong>), with what it last
     * published when {@code resolution} dropped it this run (D137).
     */
    private DumConnectorSession newSession(DumStructuredSource source, DumResolutionRun resolution) {
        return new DumConnectorSession(source.getSourceName(), source.getProviderName(),
                source.getLocale()).onDeindex((documentId, sites, locale) -> {
                    try {
                        source.deindexed(documentId, resolution == null ? Optional.empty()
                                : resolution.lastPublished(documentId));
                    } catch (RuntimeException e) {
                        log.warn("Structured source '{}' failed on deindexed '{}': {}",
                                source.getSourceName(), documentId, e.getMessage());
                    }
                    enrichmentChain.deindexed(source, documentId);
                });
    }
}
