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

package com.viglet.dumont.connector.plugin.catalog.persistence.model;

import java.io.Serial;
import java.io.Serializable;
import java.util.Collection;
import java.util.HashSet;

import com.viglet.dumont.connector.plugin.catalog.migration.DumCatalogMigrationState;
import com.viglet.core.jpa.VigletAssignableUuidGenerator;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A catalog-bridge source (roadmap <strong>D10</strong>): one institution's already-normalized
 * catalog, served as JSON by the external (Python) extraction engine. The bridge fetches
 * {@link #catalogUrl} and republishes each record to Turing under the grounding contract — it never
 * crawls or extracts, only re-indexes what the engine already produced.
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
@Builder(toBuilder = true)
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
@Entity
@Table(name = "catalog_source")
public class DumCatalogSource implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Id
    @VigletAssignableUuidGenerator
    @Column(name = "id", nullable = false)
    private String id;

    @Column
    private String name;

    @Column
    private String description;

    /** URL serving this institution's normalized catalog JSON (array, or {@code {courses:[...]}}). */
    @Column(name = "catalog_url", length = 2000)
    private String catalogUrl;

    /** Optional request header sent when fetching {@link #catalogUrl} (e.g. an API key header). */
    @Column
    private String authHeaderName;

    @Column
    private String authHeaderValue;

    @Column
    private String locale;

    /**
     * Which indexing leg this source runs on (roadmap <strong>D11</strong>). Defaults to
     * {@link DumCatalogMigrationState#SIDECAR}; flips to {@code NATIVE} only after a passing parity
     * gate. A {@code null} value (legacy rows) is read as {@code SIDECAR}.
     */
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "migration_state", length = 16)
    private DumCatalogMigrationState migrationState = DumCatalogMigrationState.SIDECAR;

    /** The migration leva this source belongs to (e.g. {@code "sigaa-federals"}), for grouping. */
    @Column
    private String leva;

    /** The recipe ref this source binds to when {@code NATIVE} (e.g. {@code "sigaa-federal"}). */
    @Column(name = "native_recipe")
    private String nativeRecipe;

    /** The public listing URL the native recipe crawls when {@code NATIVE}. */
    @Column(name = "native_listing_url", length = 2000)
    private String nativeListingUrl;

    /**
     * A declarative JSON API manifest (roadmap <strong>D92</strong>). When set, the source runs the
     * manifest through {@code DumJsonApiSource} instead of fetching {@link #catalogUrl}, and its
     * schema is the manifest's own fields.
     */
    @Lob
    @Column(name = "json_api_manifest")
    private String jsonApiManifest;

    /**
     * The values the manifest's {@code {secret:NAME}} placeholders resolve to, as a JSON object of
     * name to value. Kept apart from the manifest so the manifest can be shared and versioned, and
     * left out of the export.
     */
    @Lob
    @Column(name = "json_api_secrets")
    private String jsonApiSecrets;

    /**
     * An OAI-PMH 2.0 base URL (roadmap <strong>D315</strong>). When set, the source harvests the
     * repository through {@code DumOaiPmhSource} instead of fetching {@link #catalogUrl}, and its
     * schema is the Dublin Core one that source declares.
     */
    @Column(name = "oai_pmh_base_url", length = 2000)
    private String oaiPmhBaseUrl;

    /** The OAI-PMH metadata format to harvest; blank means {@code oai_dc}. */
    @Column(name = "oai_pmh_metadata_prefix")
    private String oaiPmhMetadataPrefix;

    /** The OAI-PMH set to harvest; blank means the whole repository. */
    @Column(name = "oai_pmh_set")
    private String oaiPmhSet;

    /**
     * Whether each OAI-PMH record's text also carries the text of its PDF, read from the
     * repository's own host only. Off unless set; nullable so the column joins an existing table.
     */
    @Column(name = "oai_pmh_full_text")
    private Boolean oaiPmhFullText;

    /**
     * Whether the full text is also indexed page by page, in {@code text_pages}, so a hit can name its
     * page (roadmap <strong>D388</strong>). Off unless set; it stores the text twice.
     */
    @Column(name = "oai_pmh_full_text_pages")
    private Boolean oaiPmhFullTextPages;

    /**
     * How the OAI-PMH repository is read (roadmap <strong>D314</strong>): blank or {@code generic}
     * maps Dublin Core; {@code dspace} harvests {@code dim} and completes each record from the
     * DSpace REST API at {@link #dspaceRestUrl}. With {@code dspace}, a null {@link #oaiPmhFullText}
     * means full text is on.
     */
    @Column(name = "oai_pmh_profile")
    private String oaiPmhProfile;

    /**
     * The source's own facet titles over the ones its OAI-PMH or DSpace schema ships (roadmap
     * <strong>D380</strong>), as JSON: field name to locale to title, such as
     * <code>{"community": {"pt_BR": "Programas"}}</code>. Blank keeps the schema's.
     */
    @Lob
    @Column(name = "oai_pmh_labels")
    private String oaiPmhLabels;

    /** The DSpace REST API base, such as {@code https://repo.example/server/api}; the DSpace profile only. */
    @Column(name = "dspace_rest_url", length = 2000)
    private String dspaceRestUrl;

    /**
     * Where the DSpace profile lists items from (roadmap <strong>D378</strong>): {@code oai},
     * {@code rest}, or blank / {@code auto}, which lists through REST when a harvest from the start
     * finds the OAI index empty while REST reports items.
     */
    @Column(name = "dspace_listing")
    private String dspaceListing;

    /** The {@code site_key} every DSpace record carries; blank means the OAI-PMH base URL's host. */
    @Column(name = "site_key")
    private String siteKey;

    /**
     * OCR for the PDFs full text is read from (roadmap <strong>D384</strong>), page by page: a page
     * with a text layer is read from it and only a scanned one is OCR'd. Off unless {@code true},
     * since OCR costs a render and a Tesseract run per scanned page; the settings below are the
     * assets sources' own (D357), and one left null keeps its default.
     */
    @Column(name = "ocr_enabled")
    private Boolean ocrEnabled;

    /** Tesseract language codes joined by {@code +}, such as {@code por+eng}; null means {@code eng}. */
    @Column(name = "ocr_language")
    private String ocrLanguage;

    @Column(name = "ocr_dpi")
    private Integer ocrDpi;

    @Column(name = "ocr_min_chars_per_page")
    private Integer ocrMinCharsPerPage;

    @Column(name = "ocr_max_unmapped_chars_per_page")
    private Float ocrMaxUnmappedCharsPerPage;

    @Column(name = "ocr_inline_images")
    private Boolean ocrInlineImages;

    /**
     * The {@code responseDate} of the last complete OAI-PMH harvest, the next run's {@code from}.
     * Written by the harvest, never by the API or an import.
     */
    @Column(name = "oai_pmh_watermark")
    private String oaiPmhWatermark;

    @Builder.Default
    @ElementCollection(targetClass = String.class, fetch = FetchType.EAGER)
    @CollectionTable(name = "catalog_sn_site", joinColumns = @JoinColumn(name = "source_id"))
    @Column(name = "sn_site", nullable = false)
    private Collection<String> turSNSites = new HashSet<>();
}
