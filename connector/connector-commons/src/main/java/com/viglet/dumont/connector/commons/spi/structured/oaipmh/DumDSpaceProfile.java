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

package com.viglet.dumont.connector.commons.spi.structured.oaipmh;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Predicate;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import com.viglet.dumont.connector.commons.spi.structured.DumEmbeddingRole;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredField;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredRecord;
import com.viglet.dumont.connector.commons.spi.structured.DumStructuredSchema;
import com.viglet.dumont.connector.commons.spi.structured.provenance.DumFieldProvenance;
import com.viglet.dumont.connector.commons.text.DumOcrSettings;
import com.viglet.turing.commons.se.field.TurSEFieldType;

import lombok.extern.slf4j.Slf4j;

/**
 * The DSpace profile of an OAI-PMH source (roadmap <strong>D314</strong>): the same harvest, read in
 * DSpace's native {@code dim} format and completed from the repository's REST API, rather than a
 * second harvester.
 *
 * <p>
 * <strong>Metadata.</strong> Each record's {@code <dim:field>} values map onto {@link #SCHEMA}:
 * {@code dc.contributor.author} (and {@code dc.creator}) to {@code authors},
 * {@code dc.contributor.advisor*} — {@code advisor1} and {@code advisor-co1} included, as Brazilian
 * repositories write them — to {@code advisors}, {@code dc.date.issued} to {@code date},
 * {@code dc.description.abstract} to {@code text}, and the handle in {@code dc.identifier.uri} to
 * {@code url}. Nothing is invented: an absent value stays absent.
 *
 * <p>
 * <strong>Community and collection.</strong> A record's {@code com_…} and {@code col_…} set specs
 * become the community and collection <em>names</em>, read once per run from
 * {@code {rest}/core/communities} and {@code {rest}/core/collections}, page by page. A set whose name
 * is not found is left out rather than indexed as its spec.
 *
 * <p>
 * <strong>The item in REST.</strong> Found by handle through {@code {rest}/pid/find}. An item REST
 * answers 401/403 for, or reports withdrawn or not discoverable, is never indexed: it is reported
 * gone. Its bundles give the {@code THUMBNAIL}'s first bitstream as {@code image} and, with full
 * text on, the {@code TEXT} bundle's extracted text, else an {@code ORIGINAL} PDF, appended to
 * {@code text}. A bitstream the public may not read adds no text; the item is still indexed. Every
 * REST URL is built from the configured base — never assumed to be {@code /server/api} — and stays
 * on its host.
 *
 * <p>
 * <strong>Site key.</strong> Every record carries {@code site_key}: the configured one, else the
 * OAI-PMH base URL's host.
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
@Slf4j
public final class DumDSpaceProfile {

    /** DSpace's native metadata format, the one this profile harvests. */
    public static final String METADATA_PREFIX = "dim";

    public static final String ADVISORS = "advisors";
    public static final String COMMUNITY = "community";
    public static final String COLLECTION = "collection";
    public static final String IMAGE = "image";
    public static final String SITE_KEY = "site_key";

    /** The schema a source with the DSpace profile publishes. */
    public static final DumStructuredSchema SCHEMA = DumStructuredSchema.builder()
            .field(DumStructuredField.builder(DumOaiPmhSource.TITLE).type(TurSEFieldType.TEXT).mandatory(true)
                    .embeddingRole(DumEmbeddingRole.TITLE).description("dc.title").build())
            .field(DumStructuredField.builder(DumOaiPmhSource.TEXT).type(TurSEFieldType.TEXT)
                    .embeddingRole(DumEmbeddingRole.BODY)
                    .description("dc.description.abstract; then the TEXT bundle or a PDF when full text is on")
                    .build())
            .field(DumStructuredField.builder(DumOaiPmhSource.ABSTRACT).type(TurSEFieldType.TEXT)
                    .description("The first dc.description.abstract, else dc.description").build())
            .field(DumStructuredField.builder(DumOaiPmhSource.AUTHORS).multiValued(true).facet(true)
                    .labels(DumOaiPmhSource.titles("Authors", "Autores"))
                    .description("dc.contributor.author, dc.creator").build())
            .field(DumStructuredField.builder(ADVISORS).multiValued(true).facet(true)
                    .labels(DumOaiPmhSource.titles("Advisors", "Orientadores"))
                    .description("dc.contributor.advisor*").build())
            .field(DumStructuredField.builder(DumOaiPmhSource.SUBJECTS).multiValued(true).facet(true)
                    .labels(DumOaiPmhSource.titles("Subjects", "Assuntos"))
                    .description("dc.subject, every qualifier").build())
            .field(DumStructuredField.builder(DumOaiPmhSource.DATE).type(TurSEFieldType.DATE)
                    .description("dc.date.issued, when it reads as a date").build())
            .field(DumStructuredField.builder(DumOaiPmhSource.DATE_TEXT)
                    .description("dc.date.issued as written, when it does not").build())
            .field(DumStructuredField.builder(DumOaiPmhSource.TYPE).multiValued(true).facet(true)
                    .labels(DumOaiPmhSource.titles("Type", "Tipo"))
                    .description("dc.type").build())
            .field(DumStructuredField.builder(DumOaiPmhSource.PUBLISHER).multiValued(true).facet(true)
                    .labels(DumOaiPmhSource.titles("Publisher", "Editora"))
                    .description("dc.publisher").build())
            .field(DumStructuredField.builder(DumOaiPmhSource.LANGUAGE).multiValued(true).facet(true)
                    .labels(DumOaiPmhSource.titles("Language", "Idioma"))
                    .description("dc.language.iso, dc.language").build())
            .field(DumStructuredField.builder(DumOaiPmhSource.URL)
                    .description("The handle in dc.identifier.uri").build())
            .field(DumStructuredField.builder(DumOaiPmhSource.RELATIONS).multiValued(true)
                    .description("dc.relation, every qualifier").build())
            .field(DumStructuredField.builder(DumOaiPmhSource.TEXT_PAGES).type(TurSEFieldType.TEXT).multiValued(true)
                    .description("An ORIGINAL PDF page by page, each value \"p. N: ...\", when pages are on")
                    .build())
            .field(DumStructuredField.builder(COMMUNITY).multiValued(true).facet(true)
                    .labels(DumOaiPmhSource.titles("Community", "Comunidade"))
                    .description("The names of the record's com_ sets").build())
            .field(DumStructuredField.builder(COLLECTION).multiValued(true).facet(true)
                    .labels(DumOaiPmhSource.titles("Collection", "Coleção"))
                    .description("The names of the record's col_ sets").build())
            .field(DumStructuredField.builder(IMAGE)
                    .description("The THUMBNAIL bundle's first bitstream").build())
            .field(DumStructuredField.builder(SITE_KEY).facet(true)
                    .labels(DumOaiPmhSource.titles("Source", "Fonte"))
                    .description("The source's site key").build())
            .build();

    /** The most {@code ORIGINAL} PDFs one item's text is looked for in. */
    static final int MAX_PDF_PROBES = 3;
    /** The page size community and collection names are read with. */
    static final int SET_PAGE_SIZE = 100;
    /** The most pages of communities, or of collections, one run reads. */
    static final int MAX_SET_PAGES = 50;
    /** The page size items are listed through REST with (D378). */
    static final int REST_PAGE_SIZE = 100;
    /** The most pages one REST listing reads: a hundred thousand items. */
    static final int MAX_REST_PAGES = 1000;
    /** The sort that keeps REST's pages stable: DSpace's default discovery configuration offers it. */
    static final String REST_SORT = "dc.date.accessioned,ASC";

    private static final String DC = "dc";
    private static final String COMMUNITY_SET = "com_";
    private static final String COLLECTION_SET = "col_";
    private static final String EMBEDDED = "_embedded";
    private static final String HANDLE = "handle";

    private final String restUrl;
    private final String restHost;
    private final DumDSpaceRest rest;
    private final boolean fullText;
    private final DumOcrSettings ocr;
    private final boolean pages;
    private final DumFullTextTally tally;
    private final String siteKey;
    private final Listing listing;

    private final List<String> notes = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, String> scopes = new HashMap<>();
    private final Map<String, String> communities = new HashMap<>();
    private Map<String, String> setNames;

    private DumDSpaceProfile(Builder builder) {
        this.restUrl = builder.restUrl;
        this.restHost = URI.create(builder.restUrl).getHost();
        this.rest = builder.rest;
        this.fullText = builder.fullText;
        this.ocr = builder.ocr;
        this.pages = builder.pages;
        this.tally = new DumFullTextTally(builder.ocr != null);
        this.siteKey = builder.siteKey;
        this.listing = builder.listing;
    }

    /**
     * @param restUrl the REST API base, such as {@code https://repo.example/server/api}; required,
     *                since a DSpace install may serve it under any path
     */
    public static Builder builder(String restUrl, DumDSpaceRest rest) {
        return new Builder(restUrl, rest);
    }

    /** The configured site key, empty when the source's host stands in. */
    public Optional<String> siteKey() {
        return Optional.ofNullable(siteKey);
    }

    /** How the source lists its items (roadmap D378). */
    public Listing listing() {
        return listing;
    }

    /**
     * Where a DSpace source lists its items from (roadmap <strong>D378</strong>). DSpace serves
     * OAI-PMH from a Solr core that only {@code dspace oai import} fills, so a repository can be
     * full while its OAI endpoint lists nothing.
     */
    public enum Listing {
        /** OAI-PMH only; an empty harvest while REST reports items ends the run partial. */
        OAI,
        /** The REST API's discovery search, on every run. */
        REST,
        /** OAI-PMH, and the REST API on a run from the start whose harvest listed nothing. */
        AUTO;

        /**
         * The listing a configured value names; blank means {@link #AUTO}.
         *
         * @throws IllegalArgumentException for any other value
         */
        public static Listing of(String value) {
            if (value == null || value.isBlank()) {
                return AUTO;
            }
            for (Listing listing : values()) {
                if (listing.name().equalsIgnoreCase(value.strip())) {
                    return listing;
                }
            }
            throw new IllegalArgumentException(
                    "Unknown DSpace listing '%s': use oai, rest or auto".formatted(value.strip()));
        }
    }

    /**
     * What a REST listing gave: the items by content id, whether every page was read, the newest
     * {@code lastModified} seen, and why it stopped when it did not finish.
     */
    record RestListing(Map<String, DumOaiPmhResponse.Item> items, boolean complete, String newest,
            String failure) {
    }

    /**
     * How many items REST's discovery search reports within the source's set, or empty when REST
     * could not say — a lookup that failed is not a count of zero.
     */
    OptionalLong restItemCount(String set) {
        try {
            Optional<String> scope = scope(set);
            if (set != null && scope.isEmpty()) {
                return OptionalLong.empty();
            }
            DumDSpaceRest.Response response = rest.get(discoverUrl(scope.orElse(null), null, 0, 1, null),
                    restHost);
            if (!response.ok()) {
                log.info("DSpace REST item count answered HTTP {}", response.status());
                return OptionalLong.empty();
            }
            JSONObject page = searchResult(new JSONObject(response.body())).optJSONObject("page");
            return page == null || !page.has("totalElements") ? OptionalLong.empty()
                    : OptionalLong.of(page.optLong("totalElements"));
        } catch (IOException | JSONException e) {
            log.info("DSpace REST item count could not be read: {}", e.getMessage());
            return OptionalLong.empty();
        }
    }

    /**
     * Lists the repository's items through REST's discovery search, sorted by accession date,
     * within the source's set, and only those modified since {@code fromDay} when one is given.
     * Each item becomes the record its OAI-PMH harvest would have given:
     * {@code oai:<repositoryIdentifier>:<handle>}, its metadata as {@code dim} fields, and its
     * owning collection and that collection's community as set specs. An item with no handle is
     * skipped, since it could not keep its id once OAI-PMH lists it.
     *
     * <p>
     * The sort only keeps pages stable while the listing runs: an item's accession date never
     * changes, where its {@code lastModified} does, and DSpace offers no {@code lastModified} sort
     * (it answers 422). An install whose discovery configuration drops
     * {@value #REST_SORT} as well is listed unsorted.
     */
    RestListing listThroughRest(String repositoryIdentifier, String set, String fromDay) {
        Optional<String> scope;
        try {
            scope = scope(set);
        } catch (IOException | JSONException e) {
            return new RestListing(Map.of(), false, null, "the set '%s' could not be resolved in REST: %s"
                    .formatted(set, e.getMessage()));
        }
        if (set != null && scope.isEmpty()) {
            return new RestListing(Map.of(), false, null,
                    "the set '%s' names no community or collection REST knows".formatted(set));
        }
        RestListing sorted = listPages(repositoryIdentifier, scope.orElse(null), fromDay, REST_SORT);
        return sorted != null ? sorted : listPages(repositoryIdentifier, scope.orElse(null), fromDay, null);
    }

    /** The listing's pages under one sort; {@code null} when the first page refuses that sort. */
    private RestListing listPages(String repositoryIdentifier, String scope, String fromDay, String sort) {
        Map<String, DumOaiPmhResponse.Item> items = new LinkedHashMap<>();
        String newest = null;
        for (int page = 0; page < MAX_REST_PAGES; page++) {
            String url = discoverUrl(scope, fromDay, page, REST_PAGE_SIZE, sort);
            JSONObject result;
            try {
                DumDSpaceRest.Response response = rest.get(url, restHost);
                if (sort != null && page == 0 && (response.status() == 400 || response.status() == 422)) {
                    log.info("DSpace REST refused the sort {} (HTTP {}); listing unsorted", sort, response.status());
                    return null;
                }
                if (!response.ok()) {
                    return new RestListing(items, false, newest,
                            "page %d of the REST listing answered HTTP %d".formatted(page, response.status()));
                }
                result = searchResult(new JSONObject(response.body()));
            } catch (IOException | JSONException e) {
                return new RestListing(items, false, newest,
                        "page %d of the REST listing failed: %s".formatted(page, e.getMessage()));
            }
            for (JSONObject object : embedded(result, "objects")) {
                Optional<DumOaiPmhResponse.Item> item = restRecord(object, repositoryIdentifier);
                if (item.isPresent()) {
                    items.put(item.get().identifier(), item.get());
                    newest = newer(newest, item.get().datestamp());
                }
            }
            JSONObject paging = result.optJSONObject("page");
            if (paging == null || page + 1 >= paging.optInt("totalPages", 0)) {
                return new RestListing(items, true, newest, null);
            }
        }
        return new RestListing(items, false, newest,
                "the REST listing stopped after %d pages".formatted(MAX_REST_PAGES));
    }

    /** One search result as its OAI-PMH record; empty when it names no item with a handle. */
    private Optional<DumOaiPmhResponse.Item> restRecord(JSONObject result, String repositoryIdentifier) {
        JSONObject inline = result.optJSONObject(EMBEDDED);
        JSONObject dso = inline == null ? null : inline.optJSONObject("indexableObject");
        if (dso == null || dso.optString(HANDLE, "").isBlank()) {
            return Optional.empty();
        }
        String id = "oai:" + repositoryIdentifier + ":" + dso.optString(HANDLE).strip();
        return Optional.of(new DumOaiPmhResponse.Item(id, dso.optString("lastModified", null), false, Map.of(),
                setsOf(dso.optString("uuid", "")), dimOf(dso.optJSONObject("metadata"))));
    }

    /** The later of two ISO instants as REST writes them; either may be absent. */
    private static String newer(String a, String b) {
        if (a == null) {
            return b;
        }
        return b != null && b.compareTo(a) > 0 ? b : a;
    }

    private String discoverUrl(String scope, String fromDay, int page, int size, String sort) {
        StringBuilder url = new StringBuilder(restUrl).append("/discover/search/objects?dsoType=ITEM");
        if (sort != null) {
            url.append("&sort=").append(sort);
        }
        url.append("&page=").append(page).append("&size=").append(size);
        if (scope != null) {
            url.append("&scope=").append(URLEncoder.encode(scope, StandardCharsets.UTF_8));
        }
        if (fromDay != null) {
            url.append("&query=").append(URLEncoder.encode("lastModified:[" + fromDay + "T00:00:00Z TO *]",
                    StandardCharsets.UTF_8));
        }
        return url.toString();
    }

    private static JSONObject searchResult(JSONObject json) {
        JSONObject embedded = json.optJSONObject("_embedded");
        JSONObject result = embedded == null ? null : embedded.optJSONObject("searchResult");
        return result == null ? new JSONObject() : result;
    }

    /**
     * The uuid of the community or collection a {@code com_…} or {@code col_…} set spec names,
     * looked up once per run; empty for no set, or for one REST does not know.
     */
    private synchronized Optional<String> scope(String set) throws IOException {
        if (set == null) {
            return Optional.empty();
        }
        if (scopes.containsKey(set)) {
            return Optional.ofNullable(scopes.get(set));
        }
        String uuid = null;
        Optional<String> handle = handleOfSet(set);
        if (handle.isPresent()) {
            DumDSpaceRest.Response response = rest.get(restUrl + "/pid/find?id="
                    + URLEncoder.encode(handle.get(), StandardCharsets.UTF_8).replace("%2F", "/"), restHost);
            if (response.ok()) {
                String found = new JSONObject(response.body()).optString("uuid", "");
                uuid = found.isBlank() ? null : found;
            }
        }
        scopes.put(set, uuid);
        return Optional.ofNullable(uuid);
    }

    /** The handle a {@code com_…} or {@code col_…} set spec was made from: {@code col_1_7} is {@code 1/7}. */
    static Optional<String> handleOfSet(String set) {
        String spec = set.strip();
        if (!spec.startsWith(COMMUNITY_SET) && !spec.startsWith(COLLECTION_SET)) {
            return Optional.empty();
        }
        String tail = spec.substring(COMMUNITY_SET.length());
        int cut = tail.indexOf('_');
        return cut <= 0 || cut == tail.length() - 1 ? Optional.empty()
                : Optional.of(tail.substring(0, cut) + "/" + tail.substring(cut + 1));
    }

    /**
     * The set specs a REST-listed item would carry in OAI-PMH: its owning collection's and that
     * collection's parent community's, the latter read once per collection. A lookup that fails
     * leaves the item without that facet rather than failing the listing.
     */
    private List<String> setsOf(String itemUuid) {
        if (itemUuid.isBlank()) {
            return List.of();
        }
        try {
            DumDSpaceRest.Response owning = rest.get(restUrl + "/core/items/" + itemUuid + "/owningCollection",
                    restHost);
            if (!owning.ok()) {
                return List.of();
            }
            JSONObject collection = new JSONObject(owning.body());
            String collectionUuid = collection.optString("uuid", "");
            String collectionHandle = collection.optString("handle", "");
            List<String> sets = new ArrayList<>();
            communityOf(collectionUuid).ifPresent(h -> sets.add(setSpec(COMMUNITY_SET, h)));
            if (!collectionHandle.isBlank()) {
                sets.add(setSpec(COLLECTION_SET, collectionHandle));
            }
            return sets;
        } catch (IOException | JSONException e) {
            log.info("DSpace item {} owning collection could not be read: {}", itemUuid, e.getMessage());
            return List.of();
        }
    }

    private synchronized Optional<String> communityOf(String collectionUuid) throws IOException {
        if (collectionUuid.isBlank()) {
            return Optional.empty();
        }
        if (!communities.containsKey(collectionUuid)) {
            DumDSpaceRest.Response response = rest.get(
                    restUrl + "/core/collections/" + collectionUuid + "/parentCommunity", restHost);
            String handle = response.ok() ? new JSONObject(response.body()).optString("handle", "") : "";
            communities.put(collectionUuid, handle.isBlank() ? null : handle);
        }
        return Optional.ofNullable(communities.get(collectionUuid));
    }

    /** A REST item's {@code metadata} map as the {@code dim} fields its OAI-PMH record would carry. */
    static List<DumOaiPmhResponse.DimField> dimOf(JSONObject metadata) {
        if (metadata == null) {
            return List.of();
        }
        List<DumOaiPmhResponse.DimField> fields = new ArrayList<>();
        for (String key : metadata.keySet()) {
            String[] parts = key.split("\\.", 3);
            if (parts.length >= 2) {
                String qualifier = parts.length == 3 ? parts[2] : null;
                valuesOf(metadata.optJSONArray(key)).forEach(text -> fields.add(
                        new DumOaiPmhResponse.DimField(parts[0], parts[1], qualifier, text)));
            }
        }
        return fields;
    }

    /** The non-blank {@code value}s of one REST metadata field, in order. */
    private static List<String> valuesOf(JSONArray values) {
        List<String> texts = new ArrayList<>();
        for (int i = 0; values != null && i < values.length(); i++) {
            JSONObject value = values.optJSONObject(i);
            String text = value == null ? "" : value.optString("value", "").strip();
            if (!text.isEmpty()) {
                texts.add(text);
            }
        }
        return texts;
    }

    /** What went wrong in REST that a run should say: names it could not read. */
    List<String> notes() {
        List<String> all;
        synchronized (notes) {
            all = new ArrayList<>(notes);
        }
        all.addAll(tally.notes());
        return List.copyOf(all);
    }

    /** One item's outcome: the record to index, or the item is gone and must not be. */
    record Outcome(Optional<DumStructuredRecord> record, boolean gone) {

        static Outcome goneItem() {
            return new Outcome(Optional.empty(), true);
        }
    }

    /**
     * Maps one {@code dim} record and completes it from REST.
     *
     * @param defaultSiteKey the site key when none is configured: the OAI-PMH base URL's host
     */
    Outcome extract(String contentId, DumOaiPmhResponse.Item item, String defaultSiteKey) {
        Optional<RestItem> found = restItem(item);
        if (found.isPresent() && found.get().gone()) {
            return Outcome.goneItem();
        }
        List<Bundle> bundles = found.map(RestItem::bundles).orElse(List.of());
        DumStructuredRecord.Builder rec = DumStructuredRecord.builder(contentId, SCHEMA);
        Dim dim = new Dim(item.dim());
        rec.set(DumOaiPmhSource.TITLE, dim.values(DC, "title", null).stream().findFirst().orElse(null),
                dimProvenance("dc.title"));
        setText(rec, dim, bundles, contentId);
        List<String> authors = new ArrayList<>(dim.values(DC, "contributor", "author"));
        authors.addAll(dim.values(DC, "creator", null));
        rec.set(DumOaiPmhSource.AUTHORS, distinct(authors), dimProvenance("dc.contributor.author"));
        rec.set(ADVISORS, distinct(dim.matching(DC, "contributor", q -> q != null && q.startsWith("advisor"))),
                dimProvenance("dc.contributor.advisor"));
        rec.set(DumOaiPmhSource.SUBJECTS, distinct(dim.matching(DC, "subject", q -> true)),
                dimProvenance("dc.subject"));
        List<String> issued = dim.values(DC, "date", "issued");
        Optional<String> date = issued.stream().map(DumOaiPmhSource::isoDate).flatMap(Optional::stream).findFirst();
        if (date.isPresent()) {
            rec.set(DumOaiPmhSource.DATE, date.get(), dimProvenance("dc.date.issued"));
        } else {
            rec.set(DumOaiPmhSource.DATE_TEXT, issued.stream().findFirst().orElse(null),
                    dimProvenance("dc.date.issued"));
        }
        rec.set(DumOaiPmhSource.TYPE, distinct(dim.values(DC, "type", null)), dimProvenance("dc.type"));
        rec.set(DumOaiPmhSource.PUBLISHER, distinct(dim.values(DC, "publisher", null)),
                dimProvenance("dc.publisher"));
        List<String> languages = new ArrayList<>(dim.values(DC, "language", "iso"));
        languages.addAll(dim.values(DC, "language", null));
        rec.set(DumOaiPmhSource.LANGUAGE, distinct(languages), dimProvenance("dc.language.iso"));
        rec.set(DumOaiPmhSource.URL, handleUrl(dim.values(DC, "identifier", "uri"), restHost).orElse(null),
                dimProvenance("dc.identifier.uri"));
        rec.set(DumOaiPmhSource.RELATIONS, distinct(dim.matching(DC, "relation", q -> true)),
                dimProvenance("dc.relation"));
        rec.set(COMMUNITY, names(item.sets(), COMMUNITY_SET), restProvenance("setSpec com_ -> core/communities"));
        rec.set(COLLECTION, names(item.sets(), COLLECTION_SET), restProvenance("setSpec col_ -> core/collections"));
        rec.set(IMAGE, firstBitstream(bundles, "THUMBNAIL").map(this::contentUrl).orElse(null),
                restProvenance("THUMBNAIL"));
        rec.set(SITE_KEY, siteKey != null ? siteKey : defaultSiteKey,
                new DumFieldProvenance("config", "siteKey", null, null));
        return new Outcome(Optional.of(rec.build()), false);
    }

    /** {@code text}: the abstract, else the description; then the full text when that is on. */
    private void setText(DumStructuredRecord.Builder rec, Dim dim, List<Bundle> bundles, String contentId) {
        List<String> parts = new ArrayList<>(dim.values(DC, "description", "abstract"));
        String locator = parts.isEmpty() ? null : "dim:dc.description.abstract";
        if (parts.isEmpty()) {
            parts.addAll(dim.values(DC, "description", null));
            locator = parts.isEmpty() ? null : "dim:dc.description";
        }
        // The card's snippet (D326): the first abstract, under Turing's own description field.
        rec.set(DumOaiPmhSource.ABSTRACT, parts.stream().findFirst().orElse(null),
                locator == null ? null : DumFieldProvenance.oaiPmh(locator));
        Optional<FullText> found = fullText ? fullText(bundles, contentId) : Optional.empty();
        if (found.isPresent()) {
            parts.add(found.get().text().text());
            locator = (locator == null ? "" : locator + " + ") + "fulltext:" + found.get().bundle() + ":"
                    + found.get().url();
            if (pages) {
                DumOaiPmhSource.setPages(rec, found.get().text(),
                        DumFieldProvenance.oaiPmh("fulltext:" + found.get().bundle() + ":" + found.get().url()));
            }
        }
        rec.set(DumOaiPmhSource.TEXT, parts.isEmpty() ? null : String.join("\n\n", parts),
                locator == null ? null : DumFieldProvenance.oaiPmh(locator));
    }

    /**
     * DSpace's own extracted text first, then the item's PDFs; the first that reads wins. With pages
     * on (D388) the PDFs come first, since the extracted text has no pages to cite.
     */
    private Optional<FullText> fullText(List<Bundle> bundles, String contentId) {
        List<FullTextCandidate> extracted = new ArrayList<>();
        bundle(bundles, "TEXT").ifPresent(b -> b.bitstreams().forEach(
                bs -> extracted.add(new FullTextCandidate("TEXT", contentUrl(bs)))));
        List<FullTextCandidate> pdfs = new ArrayList<>();
        bundle(bundles, "ORIGINAL").ifPresent(b -> b.bitstreams().stream()
                .filter(bs -> bs.name() != null && bs.name().toLowerCase(Locale.ROOT).endsWith(".pdf"))
                .limit(MAX_PDF_PROBES)
                .forEach(bs -> pdfs.add(new FullTextCandidate("ORIGINAL", contentUrl(bs)))));
        List<FullTextCandidate> candidates = new ArrayList<>(pages ? pdfs : extracted);
        candidates.addAll(pages ? extracted : pdfs);
        boolean heapExhausted = false;
        for (FullTextCandidate candidate : candidates) {
            try {
                Optional<DumFullText> text = rest.read(candidate.url(), restHost, ocr)
                        .filter(t -> !t.text().isBlank());
                if (text.isPresent()) {
                    tally.read(text.get());
                    return Optional.of(new FullText(candidate.bundle(), candidate.url(), text.get()));
                }
            } catch (DumFullText.HeapExhausted e) {
                // The next candidate, often DSpace's own extracted text, may still read (D389).
                heapExhausted = true;
                log.warn("DSpace item '{}' ran out of memory reading {}", contentId, candidate.url());
            } catch (IOException | RuntimeException e) {
                log.info("DSpace item '{}' gave no text from {}: {}", contentId, candidate.url(), e.getMessage());
            }
        }
        if (heapExhausted) {
            tally.heapExhausted(contentId);
        } else if (!candidates.isEmpty()) {
            tally.empty();
        }
        return Optional.empty();
    }

    private record FullTextCandidate(String bundle, String url) {
    }

    private record FullText(String bundle, String url, DumFullText text) {
    }

    /**
     * The item behind a record, looked up in REST by its handle; empty when the record names no
     * handle or REST could not say — the record is then indexed from its metadata alone.
     */
    private Optional<RestItem> restItem(DumOaiPmhResponse.Item item) {
        Optional<String> handle = handle(item);
        if (handle.isEmpty()) {
            log.debug("DSpace record '{}' names no handle; no REST lookup", item.identifier());
            return Optional.empty();
        }
        String url = restUrl + "/pid/find?id=" + URLEncoder.encode(handle.get(), StandardCharsets.UTF_8)
                .replace("%2F", "/");
        try {
            DumDSpaceRest.Response response = rest.get(url, restHost);
            if (response.denied()) {
                log.info("DSpace item {} is not public (HTTP {}); not indexed", handle.get(), response.status());
                return Optional.of(RestItem.GONE);
            }
            if (!response.ok()) {
                log.info("DSpace item {} was not found in REST (HTTP {}); indexed from its metadata alone",
                        handle.get(), response.status());
                return Optional.empty();
            }
            JSONObject json = new JSONObject(response.body());
            if (json.optBoolean("withdrawn", false) || !json.optBoolean("discoverable", true)) {
                log.info("DSpace item {} is withdrawn or not discoverable; not indexed", handle.get());
                return Optional.of(RestItem.GONE);
            }
            String uuid = json.optString("uuid", json.optString("id", ""));
            return Optional.of(new RestItem(false, uuid.isBlank() ? List.of() : bundles(uuid)));
        } catch (IOException | JSONException e) {
            log.info("DSpace item {} could not be read from REST: {}", handle.get(), e.getMessage());
            return Optional.empty();
        }
    }

    private record RestItem(boolean gone, List<Bundle> bundles) {
        static final RestItem GONE = new RestItem(true, List.of());
    }

    record Bundle(String name, List<Bitstream> bitstreams) {
    }

    record Bitstream(String uuid, String name) {
    }

    /** The item's bundles with their bitstreams, embedded when REST can, else one call per bundle. */
    private List<Bundle> bundles(String itemUuid) throws IOException {
        DumDSpaceRest.Response response = rest.get(
                restUrl + "/core/items/" + itemUuid + "/bundles?size=100&embed=bitstreams", restHost);
        if (!response.ok()) {
            log.info("DSpace item {} bundles answered HTTP {}", itemUuid, response.status());
            return List.of();
        }
        List<Bundle> bundles = new ArrayList<>();
        for (JSONObject bundle : embedded(new JSONObject(response.body()), "bundles")) {
            String name = bundle.optString("name", "");
            JSONObject inline = bundle.optJSONObject("_embedded");
            List<JSONObject> bitstreams;
            if (inline != null && inline.optJSONObject("bitstreams") != null) {
                bitstreams = embedded(inline.getJSONObject("bitstreams"), "bitstreams");
            } else if (needsBitstreams(name)) {
                bitstreams = bitstreamsOf(bundle.optString("uuid", ""));
            } else {
                bitstreams = List.of();
            }
            bundles.add(new Bundle(name, bitstreams.stream()
                    .map(b -> new Bitstream(b.optString("uuid", ""), b.optString("name", null)))
                    .filter(b -> !b.uuid().isBlank()).toList()));
        }
        return bundles;
    }

    private boolean needsBitstreams(String bundle) {
        return "THUMBNAIL".equals(bundle) || fullText && ("TEXT".equals(bundle) || "ORIGINAL".equals(bundle));
    }

    private List<JSONObject> bitstreamsOf(String bundleUuid) throws IOException {
        if (bundleUuid.isBlank()) {
            return List.of();
        }
        DumDSpaceRest.Response response = rest.get(restUrl + "/core/bundles/" + bundleUuid + "/bitstreams",
                restHost);
        return response.ok() ? embedded(new JSONObject(response.body()), "bitstreams") : List.of();
    }

    private static List<JSONObject> embedded(JSONObject page, String key) {
        JSONObject embedded = page.optJSONObject("_embedded");
        JSONArray array = embedded == null ? null : embedded.optJSONArray(key);
        List<JSONObject> objects = new ArrayList<>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object != null) {
                    objects.add(object);
                }
            }
        }
        return objects;
    }

    private static Optional<Bundle> bundle(List<Bundle> bundles, String name) {
        return bundles.stream().filter(b -> name.equals(b.name())).findFirst();
    }

    private static Optional<Bitstream> firstBitstream(List<Bundle> bundles, String name) {
        return bundle(bundles, name).flatMap(b -> b.bitstreams().stream().findFirst());
    }

    private String contentUrl(Bitstream bitstream) {
        return restUrl + "/core/bitstreams/" + bitstream.uuid() + "/content";
    }

    /** The names of the record's sets of one kind; a set whose name REST did not give is left out. */
    private List<String> names(List<String> sets, String prefix) {
        Map<String, String> known = setNames();
        return sets.stream().filter(s -> s.startsWith(prefix)).map(known::get).filter(Objects::nonNull)
                .distinct().toList();
    }

    /** Every community and collection name by its set spec, read once per run. */
    private synchronized Map<String, String> setNames() {
        if (setNames == null) {
            Map<String, String> names = new LinkedHashMap<>();
            readNames("communities", COMMUNITY_SET, names);
            readNames("collections", COLLECTION_SET, names);
            setNames = names;
        }
        return setNames;
    }

    private void readNames(String kind, String prefix, Map<String, String> names) {
        for (int page = 0; page < MAX_SET_PAGES; page++) {
            String url = restUrl + "/core/" + kind + "?page=" + page + "&size=" + SET_PAGE_SIZE;
            try {
                DumDSpaceRest.Response response = rest.get(url, restHost);
                if (!response.ok()) {
                    notes.add("DSpace %s names unavailable: HTTP %d from %s".formatted(kind, response.status(), url));
                    return;
                }
                JSONObject json = new JSONObject(response.body());
                for (JSONObject dso : embedded(json, kind)) {
                    String handle = dso.optString("handle", "");
                    String name = dso.optString("name", "");
                    if (!handle.isBlank() && !name.isBlank()) {
                        names.put(setSpec(prefix, handle), name.strip());
                    }
                }
                JSONObject paging = json.optJSONObject("page");
                if (paging == null || page + 1 >= paging.optInt("totalPages", 0)) {
                    return;
                }
            } catch (IOException | JSONException e) {
                notes.add("DSpace %s names unavailable: %s".formatted(kind, e.getMessage()));
                return;
            }
        }
        notes.add("DSpace %s names stopped after %d pages".formatted(kind, MAX_SET_PAGES));
    }

    /** The set spec DSpace's OAI-PMH gives a handle: {@code 123456789/7} is {@code col_123456789_7}. */
    static String setSpec(String prefix, String handle) {
        return prefix + handle.strip().replace('/', '_');
    }

    /**
     * The record's handle: from a handle URL in {@code dc.identifier.uri}, else from the OAI
     * identifier {@code oai:host:prefix/suffix}.
     */
    static Optional<String> handle(DumOaiPmhResponse.Item item) {
        for (DumOaiPmhResponse.DimField field : item.dim()) {
            if (DC.equals(field.schema()) && "identifier".equals(field.element())
                    && "uri".equals(field.qualifier())) {
                Optional<String> fromUrl = handleOfUrl(field.value());
                if (fromUrl.isPresent()) {
                    return fromUrl;
                }
            }
        }
        String identifier = item.identifier();
        if (identifier != null && identifier.startsWith("oai:")) {
            String tail = identifier.substring(identifier.lastIndexOf(':') + 1);
            if (tail.contains("/")) {
                return Optional.of(tail);
            }
        }
        return Optional.empty();
    }

    private static Optional<String> handleOfUrl(String value) {
        String text = value.strip();
        String lower = text.toLowerCase(Locale.ROOT);
        int at = lower.indexOf("/handle/");
        int length = "/handle/".length();
        if (at < 0) {
            at = lower.indexOf("hdl.handle.net/");
            length = "hdl.handle.net/".length();
        }
        if (at < 0) {
            return Optional.empty();
        }
        String handle = text.substring(at + length);
        int end = indexOfAny(handle, '?', '#');
        handle = end < 0 ? handle : handle.substring(0, end);
        handle = handle.endsWith("/") ? handle.substring(0, handle.length() - 1) : handle;
        return handle.contains("/") ? Optional.of(handle) : Optional.empty();
    }

    private static int indexOfAny(String text, char a, char b) {
        int first = text.indexOf(a);
        int second = text.indexOf(b);
        return first < 0 ? second : second < 0 ? first : Math.min(first, second);
    }

    /**
     * The first {@code dc.identifier.uri} that is a handle link a visitor can open, else the generic
     * URL rule's choice; an address on a private or dotless host is never one (D321).
     */
    static Optional<String> handleUrl(List<String> uris, String host) {
        return uris.stream().map(String::strip)
                .filter(u -> u.regionMatches(true, 0, "http", 0, 4) && handleOfUrl(u).isPresent()
                        && DumOaiPmhSource.isPublic(u))
                .findFirst().or(() -> DumOaiPmhSource.url(uris, host));
    }

    private static List<String> distinct(List<String> values) {
        Set<String> seen = new LinkedHashSet<>(values);
        return List.copyOf(seen);
    }

    private static DumFieldProvenance dimProvenance(String field) {
        return DumFieldProvenance.oaiPmh("dim:" + field);
    }

    private static DumFieldProvenance restProvenance(String locator) {
        return new DumFieldProvenance("dspace-rest", locator, null, null);
    }

    /** A record's {@code dim} values, looked up by schema, element and qualifier. */
    private record Dim(List<DumOaiPmhResponse.DimField> fields) {

        /** The values with exactly this qualifier; {@code null} means unqualified. */
        List<String> values(String schema, String element, String qualifier) {
            return matching(schema, element, q -> Objects.equals(q, qualifier));
        }

        List<String> matching(String schema, String element, Predicate<String> qualifier) {
            return fields.stream().filter(f -> schema.equals(f.schema()) && element.equals(f.element())
                    && qualifier.test(f.qualifier())).map(DumOaiPmhResponse.DimField::value).toList();
        }
    }

    public static final class Builder {
        private final String restUrl;
        private final DumDSpaceRest rest;
        private boolean fullText = true;
        private DumOcrSettings ocr;
        private boolean pages;
        private String siteKey;
        private Listing listing = Listing.AUTO;

        private Builder(String restUrl, DumDSpaceRest rest) {
            String url = restUrl == null ? "" : restUrl.strip();
            if (!(url.regionMatches(true, 0, "http://", 0, 7) || url.regionMatches(true, 0, "https://", 0, 8))
                    || URI.create(url).getHost() == null) {
                throw new IllegalArgumentException("The DSpace profile needs an http(s) REST API URL");
            }
            if (rest == null) {
                throw new IllegalArgumentException("A DSpace REST client is required");
            }
            this.restUrl = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
            this.rest = rest;
        }

        /**
         * Whether each item's text also carries its {@code TEXT} bundle, else its PDF. On by
         * default; bounded by the client's size caps and pacing.
         */
        public Builder fullText(boolean fullText) {
            this.fullText = fullText;
            return this;
        }

        /**
         * OCR for the PDFs full text is read from (D384): {@code null}, the default, is OCR off, so a
         * scanned PDF reads as empty; settings turn it on, page by page, with those settings.
         */
        public Builder ocr(DumOcrSettings ocr) {
            this.ocr = ocr;
            return this;
        }

        /**
         * Also index an ORIGINAL PDF page by page, in {@code text_pages} (D388), reading the PDF ahead
         * of the {@code TEXT} bundle, which has no pages. Off by default.
         */
        public Builder pages(boolean pages) {
            this.pages = pages;
            return this;
        }

        /** The {@code site_key} every record carries; blank means the OAI-PMH base URL's host. */
        public Builder siteKey(String siteKey) {
            this.siteKey = siteKey == null || siteKey.isBlank() ? null : siteKey.strip();
            return this;
        }

        /** Where the source lists its items from (D378); {@code null} means {@link Listing#AUTO}. */
        public Builder listing(Listing listing) {
            this.listing = listing == null ? Listing.AUTO : listing;
            return this;
        }

        public DumDSpaceProfile build() {
            return new DumDSpaceProfile(this);
        }
    }
}
