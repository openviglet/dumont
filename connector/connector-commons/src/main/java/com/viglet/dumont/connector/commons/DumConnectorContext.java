/*
 *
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

package com.viglet.dumont.connector.commons;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.viglet.dumont.connector.commons.domain.DumConnectorIndexing;
import com.viglet.dumont.connector.commons.domain.DumIndexingSchema;
import com.viglet.dumont.connector.commons.domain.DumJobItemWithSession;
import com.viglet.dumont.connector.commons.spi.structured.enrich.DumPendingEnrichmentStore;

public interface DumConnectorContext {
    boolean addJobItem(DumJobItemWithSession dumJobItemWithSession);

    void finishIndexing(DumConnectorSession session, boolean standalone);

    /**
     * Declares a source's field schema to the configured search backend before its documents
     * (roadmap <strong>D63</strong>). A no-op by default, so a plugin or test context that predates
     * provisioning is unchanged.
     *
     * @param schema the site, locale and declared fields
     * @return why the backend did not take the schema, or empty (D139)
     */
    default Optional<String> provisionSchema(DumIndexingSchema schema) {
        // No backend to declare to.
        return Optional.empty();
    }

    /**
     * Forgets the ledger rows of ids the index does not hold (roadmap <strong>D341</strong>), so the
     * full run about to start sends them again instead of skipping them as unchanged. A site that
     * was recreated or emptied would otherwise stay empty after Index All, because the ledger still
     * says every item was sent. Called before a full run only; when the index cannot report what it
     * holds for a site, nothing is forgotten.
     *
     * <p>
     * A no-op by default: a context with no ledger has nothing to forget.
     *
     * @param source   the source about to run, which is also the {@code source_apps} value asked by
     * @param provider the connector provider, for the ledger lookup
     * @param sites    the sites the source publishes to
     * @return whether the index lacks anything of this source — a row was forgotten, or a site
     *         holds none of its documents — so an incremental source must list everything this run
     */
    default boolean forgetUnindexed(String source, String provider, Collection<String> sites) {
        return forgetUnindexed(source, provider, sites, source);
    }

    /**
     * {@link #forgetUnindexed(String, String, Collection)} asking the index by the
     * {@code source_apps} value the source's documents carry (roadmap <strong>D382</strong>), which
     * is not always its name: a DB source publishes under {@code dumont-jdbc}. Asked by a value the
     * documents do not carry, the index answers that it holds nothing, and every row is forgotten.
     *
     * @param sourceApps the {@code source_apps} value the source stamps on what it publishes
     */
    default boolean forgetUnindexed(String source, String provider, Collection<String> sites,
            String sourceApps) {
        return false;
    }

    /**
     * Why a run cannot publish to its sites (roadmap <strong>D342</strong>): one does not exist in
     * the search backend, or lacks the run's locale. A connector that does not provision its site
     * asks this before its first batch and, given a reason, ends the run with it instead of sending
     * batches the backend refuses one by one. Empty by default and whenever the backend cannot say.
     *
     * @param sites  the sites the run publishes to
     * @param locale the run's locale, or {@code null} when each document carries its own
     * @return the first reason found
     */
    default Optional<String> missingSite(Collection<String> sites, Locale locale) {
        return Optional.empty();
    }

    /**
     * Deindexes an explicitly named set of ids (roadmap <strong>D68</strong>), so a deliberate
     * repair — an operator applying an audit's orphan report — goes through the same delete job and
     * the same queue as the deindex a finished run performs, instead of deleting behind the
     * connector's back and leaving the ledger describing documents the index no longer holds.
     *
     * <p>
     * A no-op by default: a context that never owned a queue has nothing to send.
     *
     * @param session   the source, provider and locale to stamp on the delete jobs
     * @param objectIds the ids to remove
     * @param sites     the sites to remove them from
     * @return how many delete jobs were queued
     */
    default int deIndexById(DumConnectorSession session, Collection<String> objectIds,
            List<String> sites) {
        return 0;
    }

    /**
     * Keeps ids alive in the current run without re-sending them (roadmap <strong>D104</strong>):
     * their tracking rows take the session's transaction, so a sweeping finish does not deindex
     * them. For a source that knows an item is unchanged and still present but did not fetch it
     * again. A no-op by default.
     *
     * @return how many tracked ids were kept
     */
    default int keepAlive(DumConnectorSession session, Collection<String> objectIds) {
        return 0;
    }

    /**
     * Records how a run ended (roadmap <strong>D96</strong>), before its
     * {@link #finishIndexing finish}: whether it stopped short of the whole source, and the
     * notes that say why, so the run record shows a budget stop or a rate limit instead of a
     * successful smaller run. A no-op by default.
     *
     * @param session the run
     * @param partial whether the run ended before reaching everything the source holds
     * @param notes   short human-readable notes, possibly empty
     */
    default void recordRunOutcome(DumConnectorSession session, boolean partial, List<String> notes) {
        // Nowhere to record it.
    }

    /**
     * {@link #recordRunOutcome(DumConnectorSession, boolean, List)} with the run's warnings
     * (roadmap <strong>D130</strong>): what the source says an operator must act on, which marks
     * the run as warned whether or not it is partial. A context that keeps no warnings records the
     * rest, so this defaults to dropping them.
     *
     * @param warnings short human-readable warnings, possibly empty
     */
    default void recordRunOutcome(DumConnectorSession session, boolean partial, List<String> notes,
            List<String> warnings) {
        recordRunOutcome(session, partial, notes);
    }

    /**
     * Ends a run of {@code source} that never opened a session (roadmap <strong>D132</strong>): the
     * source was not found, had nothing enabled to index, or failed before its first session. A run
     * with a session ends through {@link #finishIndexing}; this is the other way out, and what it
     * releases is the source's run lock, so a later run is not refused as already running. A no-op
     * by default.
     */
    default void endRunWithoutSession(String source) {
        // Nothing holds a run open.
    }

    List<DumConnectorIndexing> getIndexingItem(String objectId, String source, String provider);

    List<String> getObjectIdByDependency(String source, String provider,
            List<String> dependenciesObjectIdList);

    /**
     * Where a structured plugin's asynchronous enrichments wait (roadmap <strong>D358</strong>): a
     * store that survives a restart and can be answered over REST. {@code null} by default, which
     * leaves each plugin's chain as it was built.
     */
    default DumPendingEnrichmentStore pendingEnrichmentStore() {
        return null;
    }

    /**
     * How long a record may wait on an asynchronous enricher before it is published without it
     * (roadmap <strong>D358</strong>), unless its plugin says otherwise. {@code null} by default:
     * hold it until the answer arrives.
     */
    default Duration pendingEnrichmentLimit() {
        return null;
    }
}
