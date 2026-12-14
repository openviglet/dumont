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

package com.viglet.dumont.connector.plugin.catalog.export;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.viglet.dumont.connector.commons.exchange.DumSourceImportException;
import com.viglet.dumont.connector.commons.text.DumOcrSettings;
import com.viglet.dumont.connector.plugin.catalog.persistence.model.DumCatalogSource;
import com.viglet.dumont.connector.plugin.catalog.source.DumCatalogSourceProvider;
import com.viglet.dumont.connector.plugin.catalog.persistence.repository.DumCatalogSourceRepository;

import lombok.extern.slf4j.Slf4j;

/**
 * Export / import of catalog-bridge sources as a flat JSON array, so a set of institution sources can
 * be provisioned (e.g. on first run) or moved between instances. Import upserts by source name.
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
@Slf4j
@Component
public class DumCatalogExchangeProcess {

    private static final String NAME = "name";
    private static final String DESCRIPTION = "description";
    private static final String CATALOG_URL = "catalogUrl";
    private static final String AUTH_HEADER_NAME = "authHeaderName";
    private static final String AUTH_HEADER_VALUE = "authHeaderValue";
    private static final String LOCALE = "locale";
    private static final String SN_SITES = "turSNSites";
    private static final String JSON_API_MANIFEST = "jsonApiManifest";
    private static final String JSON_API_SECRETS = "jsonApiSecrets";
    private static final String OAI_PMH_BASE_URL = "oaiPmhBaseUrl";
    private static final String OAI_PMH_METADATA_PREFIX = "oaiPmhMetadataPrefix";
    private static final String OAI_PMH_SET = "oaiPmhSet";
    private static final String OAI_PMH_FULL_TEXT = "oaiPmhFullText";
    private static final String OAI_PMH_FULL_TEXT_PAGES = "oaiPmhFullTextPages";
    private static final String OAI_PMH_PROFILE = "oaiPmhProfile";
    private static final String OAI_PMH_LABELS = "oaiPmhLabels";
    private static final String DSPACE_REST_URL = "dspaceRestUrl";
    private static final String DSPACE_LISTING = "dspaceListing";
    private static final String SITE_KEY = "siteKey";
    private static final String OCR_ENABLED = "ocrEnabled";
    private static final String OCR_LANGUAGE = "ocrLanguage";
    private static final String OCR_DPI = "ocrDpi";
    private static final String OCR_MIN_CHARS_PER_PAGE = "ocrMinCharsPerPage";
    private static final String OCR_MAX_UNMAPPED_CHARS_PER_PAGE = "ocrMaxUnmappedCharsPerPage";
    private static final String OCR_INLINE_IMAGES = "ocrInlineImages";
    private static final String SOURCES = "sources";
    private static final String ACCEPTED = "a JSON array of catalog sources, or an object with a \"sources\" array,"
            + " where a source has a \"name\" and a \"catalogUrl\", \"jsonApiManifest\" or \"oaiPmhBaseUrl\"";

    private final DumCatalogSourceRepository sourceRepository;

    public DumCatalogExchangeProcess(DumCatalogSourceRepository sourceRepository) {
        this.sourceRepository = sourceRepository;
    }

    /** Serialize every configured source as a JSON array. */
    public String exportJson() {
        JSONArray array = new JSONArray();
        for (DumCatalogSource source : sourceRepository.findAll()) {
            JSONObject json = new JSONObject();
            json.put(NAME, source.getName());
            json.put(DESCRIPTION, source.getDescription());
            json.put(CATALOG_URL, source.getCatalogUrl());
            json.put(AUTH_HEADER_NAME, source.getAuthHeaderName());
            json.put(AUTH_HEADER_VALUE, source.getAuthHeaderValue());
            json.put(LOCALE, source.getLocale());
            json.put(SN_SITES, new JSONArray(source.getTurSNSites()));
            // The manifest travels (D92); its secrets never do — an export is a file people share.
            if (source.getJsonApiManifest() != null && !source.getJsonApiManifest().isBlank()) {
                json.put(JSON_API_MANIFEST, asJson(source.getJsonApiManifest()));
            }
            // The OAI-PMH binding travels (D315); its watermark is this instance's harvest state.
            json.putOpt(OAI_PMH_BASE_URL, source.getOaiPmhBaseUrl());
            json.putOpt(OAI_PMH_METADATA_PREFIX, source.getOaiPmhMetadataPrefix());
            json.putOpt(OAI_PMH_SET, source.getOaiPmhSet());
            if (Boolean.TRUE.equals(source.getOaiPmhFullText())) {
                json.put(OAI_PMH_FULL_TEXT, true);
            } else if (Boolean.FALSE.equals(source.getOaiPmhFullText())
                    && DumCatalogSourceProvider.isDSpace(source)) {
                // Off has to travel for DSpace (D314), where a missing value means on.
                json.put(OAI_PMH_FULL_TEXT, false);
            }
            if (Boolean.TRUE.equals(source.getOaiPmhFullTextPages())) {
                json.put(OAI_PMH_FULL_TEXT_PAGES, true);
            }
            json.putOpt(OAI_PMH_PROFILE, source.getOaiPmhProfile());
            if (source.getOaiPmhLabels() != null && !source.getOaiPmhLabels().isBlank()) {
                json.put(OAI_PMH_LABELS, asJson(source.getOaiPmhLabels()));
            }
            json.putOpt(DSPACE_REST_URL, source.getDspaceRestUrl());
            json.putOpt(DSPACE_LISTING, source.getDspaceListing());
            json.putOpt(SITE_KEY, source.getSiteKey());
            // OCR (D384) travels under the assets sources' keys (D357), and only once it says anything.
            if (Boolean.TRUE.equals(source.getOcrEnabled())) {
                json.put(OCR_ENABLED, true);
            }
            json.putOpt(OCR_LANGUAGE, source.getOcrLanguage());
            json.putOpt(OCR_DPI, source.getOcrDpi());
            json.putOpt(OCR_MIN_CHARS_PER_PAGE, source.getOcrMinCharsPerPage());
            json.putOpt(OCR_MAX_UNMAPPED_CHARS_PER_PAGE, source.getOcrMaxUnmappedCharsPerPage());
            json.putOpt(OCR_INLINE_IMAGES, source.getOcrInlineImages());
            array.put(json);
        }
        return array.toString(2);
    }

    @Transactional
    public void importFromFile(File file) {
        try {
            importFromString(Files.readString(file.toPath(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            log.error("Failed to read catalog export file {}: {}", file, e.getMessage());
        }
    }

    /**
     * Imports an uploaded catalog export. Unlike a first-start file, which shares its folder with
     * other connectors' exports and is skipped when it is not one of these, an upload that does not
     * parse, is not a catalog export or holds no catalog source is refused before anything is saved
     * (roadmap D376).
     *
     * @throws DumSourceImportException naming the accepted shapes
     */
    @Transactional
    public void importFromMultipartFile(MultipartFile file) {
        String payload;
        try {
            payload = new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DumSourceImportException(refusalMessage("The upload could not be read"), e);
        }
        JSONArray sources = sourcesOf(payload);
        if (sources == null) {
            throw new DumSourceImportException(refusalMessage("The file is not a catalog source export"));
        }
        if (!sources.isEmpty() && catalogEntries(sources).isEmpty()) {
            throw new DumSourceImportException(refusalMessage("The file holds no catalog source"));
        }
        catalogEntries(sources).forEach(this::upsert);
    }

    /** Parse an export and upsert each catalog source by name; non-catalog payloads are ignored. */
    @Transactional
    public void importFromString(String payload) {
        JSONArray sources = sourcesOf(payload);
        if (sources != null) {
            catalogEntries(sources).forEach(this::upsert);
        }
    }

    /** The sources of a bare array or of an object's {@code sources} array; null for anything else. */
    private static JSONArray sourcesOf(String payload) {
        String trimmed = payload == null ? "" : payload.trim();
        try {
            if (trimmed.startsWith("[")) {
                return new JSONArray(trimmed);
            }
            if (trimmed.startsWith("{")) {
                return new JSONObject(trimmed).optJSONArray(SOURCES);
            }
        } catch (JSONException e) {
            log.debug("Not a catalog export: {}", e.getMessage());
        }
        return null;
    }

    /** The entries that bind a catalog: a JSON object with a catalog URL, a manifest or an OAI-PMH endpoint. */
    private static List<JSONObject> catalogEntries(JSONArray sources) {
        List<JSONObject> entries = new ArrayList<>();
        for (int i = 0; i < sources.length(); i++) {
            JSONObject json = sources.optJSONObject(i);
            if (json != null && (json.has(CATALOG_URL) || json.has(JSON_API_MANIFEST) || json.has(OAI_PMH_BASE_URL))) {
                entries.add(json);
            }
        }
        return entries;
    }

    private static String refusalMessage(String reason) {
        return reason + "; nothing was imported. Accepted: " + ACCEPTED + ".";
    }

    private void upsert(JSONObject json) {
        String name = json.optString(NAME, null);
        if (name == null || name.isBlank()) {
            return;
        }
        DumCatalogSource source = sourceRepository.findByName(name).orElseGet(DumCatalogSource::new);
        source.setName(name);
        source.setDescription(json.optString(DESCRIPTION, source.getDescription()));
        source.setCatalogUrl(json.optString(CATALOG_URL, source.getCatalogUrl()));
        source.setAuthHeaderName(json.optString(AUTH_HEADER_NAME, source.getAuthHeaderName()));
        source.setAuthHeaderValue(json.optString(AUTH_HEADER_VALUE, source.getAuthHeaderValue()));
        source.setLocale(json.optString(LOCALE, source.getLocale()));
        source.setTurSNSites(siteNames(json.optJSONArray(SN_SITES)));
        // Either an embedded object or its text; secrets are accepted on import so a first-boot
        // provisioning file can carry them, though an export never writes them.
        if (json.has(JSON_API_MANIFEST)) {
            source.setJsonApiManifest(json.get(JSON_API_MANIFEST).toString());
        }
        if (json.has(JSON_API_SECRETS)) {
            source.setJsonApiSecrets(json.get(JSON_API_SECRETS).toString());
        }
        if (json.has(OAI_PMH_BASE_URL)) {
            source.setOaiPmhBaseUrl(json.optString(OAI_PMH_BASE_URL, null));
            source.setOaiPmhMetadataPrefix(json.optString(OAI_PMH_METADATA_PREFIX, null));
            source.setOaiPmhSet(json.optString(OAI_PMH_SET, null));
            source.setOaiPmhProfile(json.optString(OAI_PMH_PROFILE, null));
            // An embedded object or its text, like the manifest (D380).
            source.setOaiPmhLabels(json.has(OAI_PMH_LABELS) ? json.get(OAI_PMH_LABELS).toString() : null);
            source.setDspaceRestUrl(json.optString(DSPACE_REST_URL, null));
            source.setDspaceListing(json.optString(DSPACE_LISTING, null));
            source.setSiteKey(json.optString(SITE_KEY, null));
            source.setOaiPmhFullText(json.has(OAI_PMH_FULL_TEXT) ? Boolean.valueOf(json.optBoolean(OAI_PMH_FULL_TEXT))
                    : DumCatalogSourceProvider.isDSpace(source) ? null : Boolean.FALSE);
            source.setOaiPmhFullTextPages(json.optBoolean(OAI_PMH_FULL_TEXT_PAGES, false));
            importOcr(source, json);
        }
        sourceRepository.save(source);
        log.info("Imported catalog source '{}'", name);
    }

    /**
     * A source's OCR (D384), as an export wrote it: off unless {@code ocrEnabled} is true. Settings
     * that fail validation fall back to the defaults with a warning, as an assets import does, rather
     * than refusing the whole file.
     */
    private static void importOcr(DumCatalogSource source, JSONObject json) {
        DumOcrSettings ocr = new DumOcrSettings(
                json.has(OCR_INLINE_IMAGES) ? json.optBoolean(OCR_INLINE_IMAGES) : null,
                json.optString(OCR_LANGUAGE, null),
                json.has(OCR_DPI) ? json.optInt(OCR_DPI) : null,
                json.has(OCR_MIN_CHARS_PER_PAGE) ? json.optInt(OCR_MIN_CHARS_PER_PAGE) : null,
                json.has(OCR_MAX_UNMAPPED_CHARS_PER_PAGE)
                        ? Float.valueOf(json.optFloat(OCR_MAX_UNMAPPED_CHARS_PER_PAGE)) : null).normalized();
        try {
            ocr.validate();
        } catch (IllegalArgumentException e) {
            log.warn("Catalog source {} imported with default OCR settings: {}", source.getName(), e.getMessage());
            ocr = DumOcrSettings.DEFAULTS;
        }
        source.setOcrEnabled(json.optBoolean(OCR_ENABLED, false));
        source.setOcrInlineImages(ocr.inlineImages());
        source.setOcrLanguage(ocr.language());
        source.setOcrDpi(ocr.dpi());
        source.setOcrMinCharsPerPage(ocr.minCharsPerPage());
        source.setOcrMaxUnmappedCharsPerPage(ocr.maxUnmappedCharsPerPage());
    }

    /** The manifest as a JSON object, so an export stays readable; its text when it does not parse. */
    private static Object asJson(String manifest) {
        try {
            return new JSONObject(manifest);
        } catch (JSONException e) {
            return manifest;
        }
    }

    private static Collection<String> siteNames(JSONArray array) {
        List<String> sites = new ArrayList<>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                sites.add(array.getString(i));
            }
        }
        return sites;
    }
}
