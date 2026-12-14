---
title: "REST API Reference"
description: "Complete REST API reference for Viglet Dumont: connector, monitoring, indexing rules, AEM plugin, and system information endpoints."
---

Viglet Dumont exposes a REST API for triggering indexing operations, monitoring progress, managing sources, and configuring indexing rules. All endpoints use JSON and support CORS.

---

## Connector API

Base path: `/api/v2/connector`

### Health Check

```
GET /api/v2/connector/status
```

Returns `{"status": "ok"}` if the service is running.

---

### Index All Content

```
GET /api/v2/connector/index/{name}/all
```

Triggers a full indexing operation for all content in the specified source.

| Parameter | Location | Description |
|---|---|---|
| `name` | Path | Source name |

**Response:** `{"status": "sent"}`

| Status | Meaning |
|---|---|
| `200` | The run started. |
| `404` | No connector plugin manages a source with this name: `{"status": "unknown source", "reason": "..."}`. Create the source first. |
| `409` | A run for this source is already in progress: `{"status": "already running"}`. |

---

### Index Specific Content

```
POST /api/v2/connector/index/{name}
```

Indexes specific documents by their IDs.

| Parameter | Location | Description |
|---|---|---|
| `name` | Path | Source name |
| *(body)* | JSON | Array of content IDs: `["id-1", "id-2"]` |

**Response:** `{"status": "sent"}`

---

### Reindex All Content

```
GET /api/v2/connector/reindex/{name}/all
```

Deletes the existing index and reindexes all content from the source.

| Parameter | Location | Description |
|---|---|---|
| `name` | Path | Source name |

**Response:** `{"status": "sent"}`. Answers `404` and `409` exactly as [Index All Content](#index-all-content) does.

---

### Run State

```
GET /api/v2/connector/run/{name}
```

Tells you whether a source is running now, and how its last finished run ended. A full run returns as soon as it starts, so a script that starts one polls this until `state` reads `idle`, instead of watching the index's document count, which can sit still for minutes while a run is still sending.

| Parameter | Location | Description |
|---|---|---|
| `name` | Path | Source name |

**Response:**

```json
{
  "source": "repository",
  "state": "running",
  "startedAt": "2026-12-11T10:00:00Z",
  "operation": "INDEX_ALL",
  "lastRun": {
    "startTime": "2026-12-10T10:00:00Z",
    "endTime": "2026-12-10T10:21:40Z",
    "documentCount": 247,
    "partial": false,
    "notes": [],
    "warnings": []
  }
}
```

| Field | Meaning |
|---|---|
| `state` | `running` while a run holds the source, else `idle`. |
| `startedAt`, `operation` | The current run's start and kind (`INDEX_ALL`, `REINDEX_ALL`). `null` when idle. |
| `lastRun` | The most recent finished run, as [Indexing Statistics](#indexing-statistics) lists it: `partial` is `true` for a run that stopped before reaching everything, and `notes` says why. `null` before the first run. A run that failed with an error ends too: the source goes back to `idle`, and `lastRun` is partial with a warning naming the error, for example `Run failed: java.lang.NoClassDefFoundError: ...`. |

`404` when no connector plugin manages a source with this name. Every full run is counted here: one started from this API, from the scheduler, or from a connector's own `/{id}/indexAll` (AEM, Catalog, Database, Assets).

---

### Clear Indexing State

```
DELETE /api/v2/connector/ledger/{name}
```

Forgets what Viglet Dumont recorded about the source's past runs, without starting a run and without removing anything from the index. That covers the source's ledger rows, the Web Crawler's and EDS's conditional-fetch state, and the AEM once pattern's count. The next run sends every document again. Reindex all clears the same state before it starts.

| Parameter | Location | Description |
|---|---|---|
| `name` | Path | Source name |

**Response:** `{"status": "cleared"}`. `404` when no connector plugin manages the source, `409` while a run of it is in progress.

---

### Reindex Specific Content

```
GET /api/v2/connector/reindex/{name}
```

Deletes and reindexes specific documents.

| Parameter | Location | Description |
|---|---|---|
| `name` | Path | Source name |
| *(body)* | JSON | Array of content IDs |

**Response:** `{"status": "sent"}`

---

### Validate Source

```
GET /api/v2/connector/validate/{source}
```

Validates content differences between the source and the search index. Used by the Viglet Turing Double Check feature.

| Parameter | Location | Description |
|---|---|---|
| `source` | Path | Source name |

**Response:** `DumConnectorValidateDifference`: lists missing and extra documents.

---

### Answer an Asynchronous Enrichment

```
POST /api/v2/connector/enrichment/{correlationId}
```

Delivers the result of an enricher that finishes later, such as page OCR or a batch of model calls.
When such an enricher submits its work, it receives a correlation id from its service and the
record waits: it is not published, and the document it published before stays in the index. The
service posts its answer here under that id. Viglet Dumont stores it and re-indexes the record in
the background, with the answered fields merged into it.

The wait is kept in the connector's database, so it survives a restart. If no answer arrives within
[`dumont.enrichment.pending-limit`](/docs/configuration-reference/#llm-enrichment), the next run
publishes the record without those fields, and an answer that arrives after that is dropped.

| Parameter | Location | Description |
|---|---|---|
| `correlationId` | Path | The id the enricher's service was given when the work was submitted |
| *(body)* | JSON | The answered fields, keyed by the source's field names, e.g. `{"label": "finance"}` |

Like every `/api` call, the request carries the `Key` header.

| Status | Meaning |
|---|---|
| `202` | `{"status": "accepted"}`: stored, and the record is being re-indexed |
| `400` | `{"status": "undeclared fields", "fields": [...]}`: the body names fields the source does not declare. Nothing was stored, so the service can correct the answer and send it again |
| `404` | No enrichment ever waited under that id |
| `410` | The wait is over: its limit passed, the record left the source, or an answer was already merged. The answer is dropped |

---

## Orphan Reports

Base path: `/api/v2/connector/orphans`

An **orphan** is a document the search index still holds after it left the source. The content
audit never deletes one, because an orphan is only an orphan if the discovery pass that failed to
mention it was complete: a gateway that timed out, or a listing that paginated short, makes every
unlisted id look like a ghost. Deleting on that evidence would take live content out of the index.

So each audit pass writes the ids it found into a dated report and stops there. You read the
report, decide whether it describes content that genuinely went away, and then apply or discard
it. Applying goes through the connector's own de-index path, so the indexing ledger and the search
index stay in step.

The console has an **Orphan Reports** screen over these endpoints, which is the easier way to do
the review: it shows each report's id count against how many documents the site indexes, so a
report naming most of the index reads as a failed discovery pass rather than a cleanup. The
endpoints below are for scripting it.

A report is per source and per site, and only the newest one stands: a later pass supersedes the
report it replaces, and a pass that finds no orphan retracts it. A report also expires (see
[`dumont.audit.index.orphanTtl`](/docs/configuration-reference/#content-audit)), because applying
evidence that a reindex has since overtaken would delete live documents.

To produce a report on demand rather than waiting for the cron, run the audit:

```
GET /api/v2/connector/audit/{source}
```

### List Reports

```
GET /api/v2/connector/orphans
GET /api/v2/connector/orphans?source={source}
GET /api/v2/connector/orphans/{id}
```

Newest evidence first. Each report carries its `source`, `provider`, `site`, the `objectIds` it
found, `discoveredAt`, `expiresAt`, whether it has already `expired`, and a `status` of `pending`,
`applied` or `discarded`.

### Apply a Report

```
POST /api/v2/connector/orphans/{id}/apply
```

De-indexes every id in the report from its site and drops the matching ledger rows, then closes
the report. **Response:** `{ "status": "applied", "deindexed": 12 }`.

| Status | Meaning |
|---|---|
| `200` | Applied: `deindexed` says how many delete jobs were queued |
| `404` | No report carries that id, or a later pass superseded it |
| `409` | Already applied or discarded: a decision is made once |
| `410` | The evidence aged past `dumont.audit.index.orphanTtl`; re-run the audit |

### Discard a Report

```
POST /api/v2/connector/orphans/{id}/discard
```

Closes the report without deleting anything: the right answer when the source was unreachable
during the pass that produced it. **Response:** `{ "status": "discarded" }`.

---

## Logging API

Base path: `/api/v2/connector/logging`

The **indexing log** records every status a document passes through: prepared, sent to the queue,
delivered to the search engine. Each row names the document, the source that produced it and the
transaction id of the run it belonged to, so you can ask what one source did or replay a single
run end to end.

It needs a store: see [Indexing Log configuration](/docs/configuration-reference/#indexing-log). With
no engine configured the endpoints below answer with an empty page.

### Is It On?

```
GET /api/v2/connector/logging/status
```

**Response:** `{ "engine": "mongodb", "configured": true, "enabled": true, "writing": true }`.

The three flags answer different questions, and the ways a log goes wrong are exactly where they
disagree:

| Field | Answers | Read from |
|---|---|---|
| `configured` | Is an engine named and switched on? | `dumont.logging.*` properties |
| `enabled` | Does that engine actually answer? | a ping, at request time |
| `writing` | Is an appender attached that would accept a row? | the live Logback configuration |

Read them together:

| State | Means | Fix |
|---|---|---|
| `configured: false` | The log is not part of this deployment | Nothing, unless you wanted it |
| `enabled: false` | The store is named but unreachable | Check the URI and the credentials |
| `writing: false` | The store answers, but nothing writes to it | Remove any `logging.config` override; the engine derives it (before 2026.3.7 the Docker image pinned one) |
| all three `true` | The log is on, reachable and being written | n/a |

`writing` exists because the first two describe only the **reader**: this endpoint's own client.
Rows are written by a Logback appender, and since **2026.3.7** the profile that declares it is
derived from `dumont.logging.engine`, so the two cannot drift apart unless you override
`logging.config` yourself. Gate a screen on `enabled`, and use `writing` to tell an empty history
apart from one that nothing is filling.

:::note
`writing` is absent on connectors older than 2026.3.7. Absent is not `false`: those versions
cannot answer the question at all.
:::

### Read the Log

```
GET /api/v2/connector/logging/indexing
```

| Parameter | Description |
|---|---|
| `source` | Everything one source did |
| `transactionId` | Everything that happened in one run |
| `contentId` | One document's whole history |
| `status` | `PREPARE_INDEX`, `SENT_TO_QUEUE`, `RECEIVED_AND_SENT_TO_TURING`, `DEINDEXED`, … |
| `resultStatus` | `SUCCESS` or `ERROR` |
| `url` | Case-insensitive substring match on the document URL |
| `dateFrom`, `dateTo` | `YYYY-MM-DD`, inclusive |
| `page`, `pageSize` | Default `0` and `100` |
| `sort` | `desc` (default) or `asc`, by date |

Filters combine, and any you omit is simply not applied. **Response:**
`{ content, page, pageSize, totalElements, totalPages, unreadable }`.

`unreadable` counts rows the engine skipped because it could not read them. It is normally `0`.
On a Redis log carrying rows written before **2026.3.6** it will not be: those rows are not valid
JSON, and they are skipped one at a time rather than failing the query. They clear as the list
rolls past its `maxEntries`, or immediately if you delete the key.

Rows written by a connector older than 2026.3.6 carry no source or transaction id. They still
appear in an unfiltered listing (an unattributed row is a fact about an old message, not
something to hide), but they cannot answer a query that names a source.

:::note
Both engines honour every filter above. The Redis engine applies them in memory after reading the
whole list, so it slows as the log grows: pick MongoDB when you intend to query rather than tail.
:::

:::caution[A store that is down is not an empty log]
If the endpoint cannot reach its store it answers **503 Service Unavailable**, naming the engine,
never `200` with an empty page. The distinction matters: an empty page means the connector logged
nothing, a 503 means the log cannot be read and the connector may well have indexed everything.
Earlier releases returned the empty page for both, so an outage read as an idle connector.
:::

---

## Source Inference API

Base path: `/api/v2/connector/source/infer`

Proposes a structured source from a URL, previews what indexing it would produce, and indexes the
draft a human has confirmed. Nothing here publishes on its own: `infer` and `preview` write
nothing, and `infer/index` runs only on a draft you send back.

### Propose a Source

```
POST /api/v2/connector/source/infer
```

Fetches a sample of the URL, classifies its shape (`SITEMAP`, `HTML_LISTING`,
`TABULAR_LISTING`, or `UNKNOWN`) and proposes an editable draft: the strategy configuration plus a
field manifest with a type per field.

**Body:** `{ "url": "https://example.com/courses" }`

**Response:** `DumSourceDraft`: the shape, the strategy configuration, and the inferred fields.

It proposes *structure* (selectors and field types), never content, and returns `UNKNOWN` rather
than guessing when the sample gives it nothing to go on.

### Dry-Run Preview

```
POST /api/v2/connector/source/infer/preview?sampleSize=20
```

Extracts a bounded sample through the same discover → extract → enrich path a real run uses, and
reports what would happen: per-field coverage, records that would be skipped for a missing
mandatory field, and a diff against the last full index (added, changed, removed, and fields that
would go newly empty), plus a schema diff. A sampled record that waits on an asynchronous enricher
carries `"pending": true` and `"wouldIndex": false`: a run holds it back until the enricher's
service [answers](#answer-an-asynchronous-enrichment). **Writes nothing.**

| Parameter | Location | Default | Description |
|---|---|---|---|
| `sampleSize` | Query | `20` | Records to extract for the preview |

**Body:** the confirmed draft, as sent to `infer/index` below.

**Response:** `{ success, preview, message }`.

On a source's first onboarding there is no baseline, so everything reads as added.

### Index a Confirmed Draft

```
POST /api/v2/connector/source/infer/index
```

Materialises the draft into a live structured source and indexes it. This is the only endpoint of
the three that writes, and it acts on the draft in the request body: a proposal is never indexed
without being sent back.

**Body:** `{ "url", "sourceName", "siteNames": [...], "locale", "draft" }`

**Response:** `{ success, source, message }`.

---

## Monitoring API

Base path: `/api/v2/connector/monitoring`

### Get Indexing Status

```
GET /api/v2/connector/monitoring/index/{source}
```

Returns indexing status records for a specific source. Returns `404` if no records found.

---

### Get All Monitoring Data

```
GET /api/v2/connector/monitoring/indexing
```

Returns all indexing monitoring data across all sources.

---

### Get Monitoring by Source

```
GET /api/v2/connector/monitoring/indexing/{source}
```

Returns monitoring data filtered by source name.

---

### Search Monitoring Records

```
POST /api/v2/connector/monitoring/indexing/_search
```

Searches indexing monitoring records with pagination and filters.

**Request body:**

```json
{
  "source": "WKND",
  "status": "INDEXED",
  "page": 0,
  "size": 20
}
```

---

### Get Monitoring by Content IDs

```
POST /api/v2/connector/monitoring/indexing
```

**Request body:** Array of content IDs.

---

### Indexing Statistics

```
GET /api/v2/connector/monitoring/indexing/stats
GET /api/v2/connector/monitoring/indexing/stats/{source}
```

Returns the finished runs, newest first (start and end time, document count, throughput, whether the run was partial, its notes and warnings), at most 50. A source with no finished run answers an empty list.

---

## System Information API

```
GET /api/v2/connector/system-info
```

Returns runtime system information consumed by the Viglet Turing Integration → System Information page:

- Application name and version
- Java version, vendor, and JVM details
- Operating system name and version
- Physical memory (total, used, free)
- JVM heap memory (total, used, free)
- Disk space (total, used, free)

---

## Indexing Rules API

Base path: `/api/v2/connector/indexing-rule`

CRUD operations for managing regex-based indexing rules that filter content during extraction.

### List All Rules

```
GET /api/v2/connector/indexing-rule
```

### List Rules by Source

```
GET /api/v2/connector/indexing-rule/source/{source}
```

### Get Rule by ID

```
GET /api/v2/connector/indexing-rule/{id}
```

### Create Rule

```
POST /api/v2/connector/indexing-rule
```

**Request body:**

```json
{
  "name": "Exclude error pages",
  "source": "WKND",
  "attribute": "template",
  "ruleType": "IGNORE",
  "values": ["error-page", "redirect"]
}
```

### Update Rule

```
PUT /api/v2/connector/indexing-rule/{id}
```

**Request body:** Same as create.

### Delete Rule

```
DELETE /api/v2/connector/indexing-rule/{id}
```

**Response:** `true` if deleted, `false` if not found.

### Get Empty Structure

```
GET /api/v2/connector/indexing-rule/structure
```

Returns an empty model for reference.

---

## AEM Plugin API

Base path: `/api/v2/aem`

These endpoints are available when the AEM plugin JAR is loaded via `-Dloader.path`.

### Health Check

```
GET /api/v2/aem/status
```

Returns `{"status": "ok"}`.

---

### Index AEM Paths

```
POST /api/v2/aem/index/{source}
```

Triggers indexing for specific AEM content paths. Includes built-in deduplication, repeated requests for the same paths within 30 seconds are ignored.

| Parameter | Location | Description |
|---|---|---|
| `source` | Path | AEM source name (e.g., `WKND`) |
| *(body)* | JSON | `DumAemPathList` object |

**Request body:**

```json
{
  "paths": ["/content/wknd/us/en/about"],
  "event": "INDEXING",
  "recursive": false,
  "attribute": "ID"
}
```

| Field | Type | Default | Description |
|---|---|---|---|
| `paths` | string[] | *(required)* | AEM content paths |
| `event` | string | `INDEXING` | `INDEXING`, `DEINDEXING`, `PUBLISHING`, or `UNPUBLISHING` |
| `recursive` | boolean | `false` | Traverse child nodes |
| `attribute` | string | `ID` | `ID` (path-based) or `URL` (URL-based) |

**Response:** `{"status": "sent"}`

---

### AEM Source Management

CRUD operations for AEM source configurations.

#### List All Sources

```
GET /api/v2/aem/source
```

#### Get Source by ID

```
GET /api/v2/aem/source/{id}
```

#### Create Source

```
POST /api/v2/aem/source
```

**Request body:** Full `DumAemSource` JSON (see [Extending the AEM Connector, Configuration JSON](/docs/extending-aem/#aem-configuration-json)).

The source name is the path segment of the index, reindex, audit and monitoring URLs, so a name containing whitespace is refused with `400` here and on update. The DB and assets source APIs apply the same rule.

#### Update Source

```
PUT /api/v2/aem/source/{id}
```

Returns `400` if ID mismatch or the name contains whitespace, `404` if not found.

#### Delete Source

```
DELETE /api/v2/aem/source/{id}
```

#### Index All Content for Source

```
GET /api/v2/aem/source/{id}/indexAll
```

Starts a full run of the source and answers at once with `{"status": "sent"}`. It is the same run `index/{name}/all` starts, under the same lock: `409` (`already running`) while a run of the source is in progress, `404` for an unknown id. Poll [run state](#run-state) to know when it ends.

#### Get Empty Structure

```
GET /api/v2/aem/source/structure
```

Returns an empty AEM source model for reference.

---

## Source Export and Import

The AEM, database, web-crawler and assets plugins each export and import their own sources. `{type}` is `aem`, `db`, `wc` or `assets`.

```
GET  /api/v2/{type}/source/export
POST /api/v2/{type}/source/import?mode=add|replace|merge&dryRun=true|false
```

Export downloads a ZIP holding `export.json` with every source of that type. Import takes, as the multipart `file`, any of:

- that ZIP;
- the `export.json` taken out of it, an object with a `sources` array;
- a single source object, with its `name` (`title` for a web-crawler source), which imports as that one source.

A source may leave out any of its lists (an AEM source's `localePaths`, `attributes` or `models`, a model's `targetAttrs`, a web-crawler source's lists); a list left out imports as empty.

The shape is read from the content, not the file name. An upload that is none of these, or does not parse, answers `400` naming the accepted shapes, in every mode and in a dry run, and nothing is imported.

| `mode` | What happens |
|--------|--------------|
| `add` (default) | The file's sources are created. A source that already exists is skipped: AEM matches by id or name, the other plugins by id. An AEM, DB or assets source whose name contains whitespace is skipped and logged, and the rest of the file is still imported; the same holds for the export files read on first start. Nothing is changed or removed. |
| `replace` | The file becomes the whole set for that type. Every existing source of the type is deleted and the file's sources are created, in one transaction. Ids are regenerated; names are kept, so indexing history, rules and statistics stay attached. |
| `merge` | The file updates the sources it names and leaves the rest alone. A source whose name is in the file is deleted and recreated from it, a new name is created, and an existing source the file does not name is kept. One transaction, as with `replace`. |

A replace or merge is refused with `400` and changes nothing when the file cannot be read, or when a source name in it is blank, repeated, or (except for web-crawler sources, whose names are display titles) contains whitespace. The message names every offending entry. An unknown `mode` also answers `400`.

To see what a replace or merge would do before running it, send the same file with `dryRun=true`. Nothing is written, and the answer lists the source names by outcome:

```json
{ "create": ["manuals"], "overwrite": ["docs"], "remove": ["legacy"], "invalid": [] }
```

In the console, every source list (AEM, database, web crawler and assets) has one **Import ZIP or JSON** action, which sends the file as it is and runs this dry run first. If the file replaces no existing source, it is merged at once and a message counts what was created. If it does replace one, a dialog names the sources to be replaced and created and asks you to confirm before anything is written. A checkbox in the dialog also deletes the sources the file leaves out, which turns the merge into a replace, and lists them by name first. A name the server would refuse blocks the confirm.

`remove` holds the sources the file does not name, which a replace would delete; for a merge it is always empty. A non-empty `invalid` means the import itself would be refused. The dry run reads the file with the same matching code as the import, so the two cannot disagree. `dryRun` with `mode=add`, or with a file that cannot be read, answers `400`.

The catalog and EDS plugins have their own export shapes and import in add mode only (`POST /api/v2/catalog/source/import`, `POST /api/v2/eds/source/import`). They refuse a file they cannot use in the same way: an upload that does not parse or is not their export answers `400` naming what they accept, and nothing is imported. The catalog import takes a JSON array of sources or an object with a `sources` array (see [Catalog connector](/docs/connectors/catalog/)). The EDS import takes the ZIP its export wrote, whose `export.json` names each source by `title`.

---

## Related Pages

| Page | Description |
|---|---|
| [AEM Connector](/docs/connectors/aem/) | AEM indexing flow, event listeners, and manual triggering |
| [Connectors Overview](/docs/connectors/overview/) | All connectors and how they're managed |
| [Viglet Turing: Integration](https://turing.viglet.org/docs/integration/) | Viglet Turing admin console for managing connectors |
