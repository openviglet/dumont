---
title: "Catalog & JSON API Connector"
description: "Index an already-normalized catalog feed, or any paged JSON API declared as a manifest: paging, call budgets, field mapping and incremental expiry, with no Java code."
---

The Catalog connector republishes records that already exist as JSON. A source runs in one of two modes:

- **Catalog URL**: one GET of a URL that returns a JSON array of records, or a `{ "courses": [...] }` envelope, with the fields of the built-in course schema.
- **JSON API manifest**: any paged JSON API (a job board, a product catalog, a partner feed). You describe the request, the paging, the call budget and the field mapping in a JSON manifest, and Viglet Dumont runs it. You don't write any Java.

When a source has a manifest, the manifest replaces the catalog URL and the manifest's fields become the schema.

The connector ships as `catalog-plugin.jar` and is bundled in the Docker image.

---

## Creating a source

In the console, open **Catalog Sources** and create a source:

1. **General**: a unique name, the Semantic Navigation site to publish to, and the locale (for example `pt_BR`).
2. **Connection**: either the **Catalog URL**, or the **JSON API** section:
   - **Manifest**: the JSON manifest described below.
   - **Secrets**: a JSON object with the values of the manifest's `{secret:NAME}` placeholders, for example `{"appKey": "..."}`.

Saving checks the manifest. If it does not parse, or it uses a secret that is not set, the save is refused with the reason. Use **Index All** to run the source, or let the scheduler run it.

The Semantic Navigation site does not have to exist. Before a full run sends any record, it declares the source's fields to Viglet Turing:

- **A site that does not exist** is created on the first enabled search engine instance Viglet Turing lists.
- **A field the site holds with another type or cardinality** is recreated as the source declares it. For example, a new site's template has a single-valued `author`, and the DSpace profile declares `author` with several values. The run then indexes into the recreated field.
- **Anything Viglet Turing still refuses** is recorded as a warning on the run, and the records are indexed into the site's current schema.

---

## Manifest reference

```json
{
  "name": "jobs",
  "version": 1,
  "request": {
    "method": "GET",
    "url": "https://api.example.com/v1/jobs/search/{page}?app_id={secret:appId}&app_key={secret:appKey}&results_per_page={size}",
    "headers": { "Accept-Language": "pt-BR" }
  },
  "paging": { "mode": "page", "start": 1, "size": 50, "maxPages": 20, "totalPath": "count" },
  "budget": { "maxCallsPerRun": 20, "callsPerMinute": 25, "callsPerDay": 250, "callsPerMonth": 2500 },
  "incremental": { "expiry": "P7D" },
  "records": "results",
  "id": "id",
  "fields": [
    { "name": "title", "path": "title", "type": "TEXT", "role": "TITLE", "mandatory": true },
    { "name": "description", "path": "description", "type": "TEXT", "role": "BODY" },
    { "name": "company", "path": "company.display_name", "facet": true },
    { "name": "city", "path": "location.area[3]", "facet": true },
    { "name": "salary", "path": "salary_min", "type": "DOUBLE" },
    { "name": "url", "path": "redirect_url", "mandatory": true }
  ]
}
```

### `request`

| Key | Description |
|---|---|
| `method` | `GET` (default) or `POST`. |
| `url` | The URL template. Placeholder values are URL-encoded. |
| `headers` | Header templates, for example `"Authorization": "Bearer {secret:token}"`. |
| `body` | The JSON body of a `POST`. Write it as an object. A numeric placeholder that is a whole string value (`"page": "{page}"`) is sent as a number. |

Placeholders work in the URL, the headers and the body:

| Placeholder | Value |
|---|---|
| `{page}` | The page number, counting up from `paging.start`. |
| `{offset}` | The record offset, counting up from `paging.start` in steps of `paging.size`. |
| `{size}` | `paging.size`. |
| `{cursor}` | The cursor the previous response returned (empty on the first call). |
| `{secret:NAME}` | The value of `NAME` in the source's **Secrets**. |

Keep keys in secrets, not in the manifest. A manifest can then be shared and versioned, and the export (`/api/v2/catalog/source/export`) includes the manifest but never the secrets.

### `paging`

| Key | Description |
|---|---|
| `mode` | `none` (one call, the default), `page`, `offset` or `cursor`. |
| `start` | The first page (default `1`) or offset (default `0`). |
| `size` | Records per call. A response with fewer records than `size` is treated as the last page. Required for `offset`. |
| `maxPages` | The most calls one walk makes. |
| `cursorPath` | For `cursor` mode: where the next cursor sits in a response. |
| `totalPath` | Where the total record count sits in a response. The walk stops once it has that many. |

The walk also stops on an empty page, a blank or repeated cursor, and a page that only holds ids it has already seen.

### `budget`

| Key | Description |
|---|---|
| `maxCallsPerRun` | The most calls one run makes. |
| `callsPerMinute` | The pace. Calls are spaced so no minute holds more than this. |
| `callsPerDay` | The most calls in one UTC day, counted across runs. |
| `callsPerWeek` | The most calls in one week (Monday to Sunday, UTC). |
| `callsPerMonth` | The most calls in one calendar month. |

Daily, weekly and monthly counts are stored in the connector database, so they survive a restart. A failed call still counts, because the provider counted it too.

### `records`, `id` and `fields`

- `records` is the path to the record array in each response (`results`, `data.listVagas`). Use `$` (the default) when the response is the array itself.
- `id` is the path to each record's id, relative to the record. A record without an id is skipped.
- Each field has a `name` (the field in the index) and a `path` (where the value is in the record, defaulting to the name), plus optional `type` (`STRING`, `TEXT`, `INT`, `LONG`, `FLOAT`, `DOUBLE`, `BOOL`, `DATE`, `CURRENCY`), `multiValued`, `facet`, `mandatory` and `role` (`TITLE`, `SUMMARY`, `BODY` for the RAG embedding).
- A facet field can carry `labels`, its filter title per locale: `"labels": {"en_US": "Company", "pt_BR": "Empresa"}`. Write a locale as `pt` or `pt_BR`; `default` names the title for a locale no other key names. A key written any other way (`pt-BR`) stops the manifest from saving, and the error gives the spelling to use. Without labels, the search shows the field name as the title. See [Facet titles](#facet-titles).

Paths are dotted keys with optional array indexes: `company.display_name`, `locations[0].city`. A key applied to an array reads it from every element, so `skills.name` gives the list of skill names.

The connector never invents values. A record missing a `mandatory` field is not published, and a value that does not fit its type (text in a `DOUBLE` field) is dropped rather than converted.

### Facet titles

Viglet Turing titles a filter with the field's label in the search's language. The connector sends the labels a source declares when its first run creates the field on the SN site. The OAI-PMH and DSpace schemas come with English and Brazilian Portuguese titles for every facet (`subjects` is "Assuntos" on a `pt_BR` site), and a JSON API manifest declares its own with `labels`.

An OAI-PMH or DSpace source can replace those titles with its own through `oaiPmhLabels`, a JSON object of field name to locale to title:

```json
"oaiPmhLabels": { "author": { "pt_BR": "Autoria" }, "community": { "pt_BR": "Programa" } }
```

Each title replaces the schema's in that locale only: above, `author` keeps "Authors" in `en_US`. A field the schema does not declare, or a locale written as `pt-BR`, stops the source from saving, and the error names the field or gives the spelling to use. The setting travels with the source's export and import. Changing it does not start a full harvest over.

Labels are only written when a field is created. A field that already exists on the site keeps the titles it has, so a title you set in the Viglet Turing console is never overwritten. To give an existing field the connector's titles, set them in the console.

The first run after a field's labels change sends every document of the source again once, because the labels are part of what the connector compares to skip unchanged documents.

---

## How a run ends

| The walk… | What happens to records the run did not fetch |
|---|---|
| reached the end of the API | Removed from the index (the normal sweep). |
| stopped at `maxPages`, a call budget, or a failed call | Kept. The run publishes what it fetched and removes nothing. |
| reached the end but listed no record at all, after an earlier run indexed some | Kept. An empty listing is far more often an outage than a source that emptied, so the run removes nothing and its note says the sweep was skipped. To clear a source that really is empty, delete it. |

A rate limit is not a failed call at first. When the API answers 429 or 503, the walk waits for the `Retry-After` it sent (ten seconds when it sent none, five minutes at most) and asks again, up to three times. Only a limit that outlasts those retries fails the call. The retries are not counted against the call budget.

### Incremental sources

An API with a tight budget may never return everything in one run, so the sweep would never run and stale records would stay in the index. Declare the source incremental:

```json
"incremental": { "expiry": "P7D" }
```

With `incremental` set, a run never sweeps. The connector stores when it last saw each record, and at the end of each run it removes only the records unseen for longer than `expiry` (an ISO-8601 duration: `P7D` is seven days, `PT12H` is twelve hours). A run that failed before it fetched anything removes nothing.

---

## OAI-PMH repositories

A catalog source can harvest any OAI-PMH 2.0 repository instead of a JSON API: DSpace, EPrints, an OJS journal, Tainacan or Koha. In the console, open the source's **Connection** tab and fill the **OAI-PMH repository** card: **Base URL** is the repository's OAI endpoint (for example `https://repo.example.org/server/oai/request`). A source uses either a base URL or a JSON API manifest, never both: the form refuses to save one with both, and so does the API. Through the API or an import file the same settings are `oaiPmhBaseUrl` and the fields below.

| Form field | API field | Default | What it does |
|---|---|---|---|
| Metadata prefix | `oaiPmhMetadataPrefix` | `oai_dc` | The metadata format asked for. Only its Dublin Core (`dc:`) elements are read. |
| Set | `oaiPmhSet` | none | One OAI set (a collection) to harvest instead of the whole repository. |
| Full text from PDFs | `oaiPmhFullText` | off | Also read each record's PDF and add its text to `text`. See below. |
| none (API and import only) | `oaiPmhLabels` | none | This source's own facet titles, replacing the schema's per locale. See [Facet titles](#facet-titles). |

Each run follows `resumptionToken` to the end. The first run harvests everything and sweeps like any source. Later runs ask only for what changed since the last complete harvest (`from`, as a day), and do not sweep. A record the repository marks deleted leaves the index on that run. A repository that keeps no deletion records never reports them, so its removals leave on the next full harvest. Changing the address, the format, the set or the full-text switch starts over with a full harvest.

Dublin Core becomes these fields: `title`, `text` (the descriptions), `abstract` (the first description), `author` (every creator), `subjects`, `publication_date` (when it reads as a date, else `dateText`), `type`, `publisher`, `language`, `relations` and `url`.

`author`, `publication_date` and `abstract` are Viglet Turing's own names for the author, the date and the snippet, the ones a WordPress post carries too. An SN site that holds both a WordPress site and a repository therefore has one author facet, one date that result cards, the Newest sort and period facets read, and one snippet. The [WordPress plugin](https://turing.viglet.org/docs/integrations/wordpress/), part of Viglet Turing, declares `author` with several values, as the connector does, so a site whose `author` holds one value is migrated on the first run (see [Creating a source](#creating-a-source)). The `url` is the record's handle or DOI link when it has one, else a web address on the repository's own host, else its first web address. An address a visitor cannot open is never used: one on a private, loopback or link-local IP, or on a name without a dot such as `intranet`, which some repositories leak into their records. Nothing is filled in that the record does not hold. A repository that answers 429 or 503 is retried after its `Retry-After`, up to three times.

### Full text

With **Full text from PDFs** on, the connector looks at each record's `dc:identifier` and `dc:relation` values for web addresses on the repository's own host, the host of the base URL. Addresses ending in `.pdf` are tried first, then the others, at most three per record. The first one that answers with a PDF (served as `application/pdf`, or a generic binary from a `.pdf` address) has its text appended to `text`, after the descriptions. An article or item page is read only for the PDF its `citation_pdf_url` tag names, which journal and repository systems such as OJS and DSpace put on it; that PDF is fetched in its place. No other link on the page is followed.

- **Same host only.** An address on any other host is never fetched, and neither is a redirect that leaves the host. A leading `www.` does not count as another host, so a journal harvested at `www.journal.example` still reads PDFs from `journal.example`.
- **Capped.** A PDF over 50 MiB is not read, and its text is cut at one million characters.
- **Polite.** Downloads are spaced one second apart, and a 429 or 503 is retried after its `Retry-After`, like the harvest.
- **Never fatal.** A PDF that fails or holds no text leaves the record as its metadata describes it.

Full text costs a request per address tried, so a large repository takes longer to harvest. It is off by default.

#### Page by page

A thesis is cited by page, so a hit should be able to say where it matched. With **Page by page** on (`oaiPmhFullTextPages: true`), shown once full text is on, the connector also writes the PDF's text into `text_pages`, one value per page that holds text, each starting with its number: `p. 12: ...`. Viglet Turing's highlighting returns the value a hit matched, so a snippet from `text_pages` carries its page. To show it, mark `text_pages` as highlighted on the SN site. `text` is unchanged and still holds the whole text.

- **Stored twice.** The text is indexed in `text` and again in `text_pages`, so the index grows by about the size of the full text. It is off by default.
- **PDFs only.** Only a PDF has pages. Under the DSpace profile, the item's `ORIGINAL` PDF is read before DSpace's extracted `TEXT` bundle while this is on, since the extracted text has no pages.
- Turning it on or off clears the watermark, so the next run reads every item again, and it travels with the source's export and import.

#### Scanned PDFs (OCR)

A scanned thesis is a PDF of page images with no text layer, so full text alone reads it as empty. A source can OCR those pages: OCR is off by default. In the console, the **OCR** card appears under the OAI-PMH card once full text is on; turn on **OCR scanned PDFs**, and the settings below show. Through the API or an import file they are the fields in the table. OCR needs Tesseract on the machine that runs the connector, which the Docker image ships (see [OCR on PDF pages](/docs/connectors/filesystem/#ocr-on-pdf-pages)). It applies to both the generic full text and the DSpace profile's `ORIGINAL` PDFs; the text DSpace already extracted into its `TEXT` bundle is read as is.

| Field | Default | What it does |
|-------|---------|--------------|
| `ocrEnabled` | `false` | OCR the pages of a fetched PDF that have no readable text layer. Off, a scanned PDF adds no text. |
| `ocrLanguage` | `eng` | Tesseract language codes joined by `+`, e.g. `por+eng`. |
| `ocrDpi` | chosen by Tika | The resolution a page is rendered at before OCR, from 72 to 1200. |
| `ocrMinCharsPerPage` | 10 | A page with fewer text-layer characters than this is OCR'd. |
| `ocrMaxUnmappedCharsPerPage` | 10 | A page with more characters that do not map to Unicode than this is OCR'd. |
| `ocrInlineImages` | `false` | Also OCR every image placed inside a page. |

These are the same settings an assets source has, with the same limits: a value out of range is refused with a 400 when the source is saved. Turning OCR on or off, or changing a setting while it is on, clears the source's watermark, so the next run reads every item again rather than only the ones changed since the last harvest. The settings travel with the source's export and import.

A run that OCR'd any page notes it in its run record, for example `OCR ran on 40 page(s) in 3 item(s)`. Under the DSpace profile, a run also counts the items that named a file but gave no text, and with OCR off it adds that a scanned one reads as empty, which is the sign that the repository holds scans.

OCR uses the same memory limits as an assets source (see [OCR and memory](/docs/connectors/filesystem/#ocr-and-memory)). An item whose PDF still runs out of memory is indexed from its metadata, without that text, and the harvest goes on. Under the DSpace profile, the item's next file is tried first, often the text DSpace already extracted. If no file gives text, the run record names the item, for example `1 item(s) ran out of memory reading their text and were indexed without it: oai:repo:123; raise the heap or lower the OCR DPI`.

### DSpace

Most Brazilian university repositories run DSpace. Its `oai_dc` output merges authors with advisors and drops the community and collection, so a DSpace repository is better read with the **DSpace profile**: the same harvest, in DSpace's own `dim` format, with each item completed from the DSpace REST API. Turn on **DSpace profile** in the OAI-PMH card and fill **DSpace REST API URL**. That is the REST base on the repository's host, usually ending in `/server/api`. The connector never guesses it, because an install can serve it under any path, such as `/repository/api`. Through the API or an import file, the same settings are `oaiPmhProfile: "dspace"`, `dspaceRestUrl` and `siteKey`.

| Form field | API field | Default | What it does |
|---|---|---|---|
| DSpace profile | `oaiPmhProfile` | `generic` | `dspace` reads the repository as DSpace. The metadata prefix is then always `dim`. |
| DSpace REST API URL | `dspaceRestUrl` | none, required | The REST base the items, names and files are read from. |
| Site key | `siteKey` | the base URL's host | Stored on every record as `site_key`, to tell this repository apart in a shared index. |
| Full text | `oaiPmhFullText` | **on** | Adds each item's text after the abstract. Only `false` turns it off. |
| Item listing | `dspaceListing` | `auto` | Where the items are listed from: `auto`, `oai` or `rest`. See [An empty OAI index](#an-empty-oai-index). |

Each `dim` record becomes these fields:

| Field | From |
|---|---|
| `title` | `dc.title` |
| `author` | `dc.contributor.author`, then `dc.creator` |
| `advisors` | `dc.contributor.advisor` and its numbered forms (`advisor1`, `advisor-co1`) |
| `publication_date` | `dc.date.issued` as a year, month, day or instant; else `dateText` as written |
| `abstract` | the first `dc.description.abstract` (else `dc.description`) |
| `text` | `dc.description.abstract` (else `dc.description`), then the full text |
| `subjects` | `dc.subject`, every qualifier (`cnpq` included) |
| `type`, `publisher`, `language` | `dc.type`, `dc.publisher`, `dc.language.iso` and `dc.language` |
| `url` | the handle link in `dc.identifier.uri`, never one on a private address |
| `relations` | `dc.relation`, every qualifier |
| `community`, `collection` | the names of the record's `com_` and `col_` sets |
| `image` | the first file of the item's `THUMBNAIL` bundle |
| `site_key` | the source's site key |

Nothing is filled in that the record does not hold. Community and collection names are read from the REST API once per run, page by page. A set whose name REST does not give is left out rather than indexed as `com_123456789_7`.

Each item is looked up in REST by its handle. An item that REST reports withdrawn or not discoverable, or that answers 401 or 403 (private), is removed from the index and never indexed. A withdrawn item that the OAI-PMH feed marks deleted leaves the same way. DSpace 8 marks both withdrawn and private items deleted in OAI-PMH, but only as of its last `oai import`; an item hidden after that import is still served as live, and the REST check is what drops it. An item REST cannot find is indexed from its metadata alone.

With full text on, the connector reads the item's `TEXT` bundle first, which holds the text DSpace already extracted. When there is no `TEXT` bundle, it reads the item's `ORIGINAL` PDFs, at most three. The limits of the generic full text apply: the REST host only, 50 MiB and one million characters per file, and a 429 or 503 retried after its `Retry-After`. REST calls are spaced half a second apart. A file the public may not read (401, 403, an embargo) adds no text, and the item is still indexed with its metadata. A lookup, its bundles and one text file take about four requests per item, so the first harvest of a few hundred items runs for several minutes.

#### An empty OAI index

DSpace's OAI-PMH answers from its own index, which is built by `dspace oai import`. A repository that never ran it answers `noRecordsMatch` to every harvest, even though the site shows items. When a first or full harvest lists no records, the connector asks the REST API how many items the repository holds (within the source's set, when it has one). What happens next depends on **Item listing**:

- **`auto`**, the default. If REST reports items, they are listed through REST's search instead, and the run note says so: "OAI-PMH listed no records while the REST API reports 247 items; the repository's OAI index is probably empty (`dspace oai import`)". Each item gets the id OAI-PMH would give it, `oai:<repository identifier>:<handle>`, read from the repository's `Identify` answer, so once the import runs and OAI-PMH lists the same items, they update the same documents instead of duplicating them. No date is stored, so every run starts from the beginning and asks OAI-PMH first until its index is filled.
- **`oai`**. Nothing is listed through REST. If REST reports items, the run ends partial with the same note, and keeps what earlier runs indexed.
- **`rest`**. Every run lists through REST and never harvests OAI-PMH. Later runs ask only for items modified since the newest one listed.

Items listed through REST go through the same mapping as `dim` records, with `community` and `collection` taken from each item's owning collection. REST reports no deletions, so an item removed from the repository leaves the index on the next full run, as with a repository that keeps no deletion records. A run that cannot finish listing through REST (an error on a page, or an `Identify` answer that declares no repository identifier) ends partial and removes nothing.

If REST reports no items either, the run finishes with a note that names the import and stores no date for the next run to ask from. A full harvest that lists nothing keeps what earlier runs indexed, so a repository rebuilding its OAI index does not empty the search while it does. A later incremental run that lists nothing is an ordinary quiet day: it carries no note and asks REST nothing.

#### Try it against a local DSpace

The repository's `catalog/dspace-dev/` folder runs a DSpace 8 backend in Docker, with REST at `http://localhost:18080/server/api` and OAI-PMH at `http://localhost:18080/server/oai/request`. A seed script fills it with a small fictional repository: one community, two collections, and nine items. Four of the items carry a PDF, one is withdrawn, and two are private. One of the private items is hidden after the OAI index was built, so only the REST check can drop it. The folder's `e2e.py` creates a source with the DSpace profile over the connector's API, harvests the repository into a local Viglet Turing, and checks the result: a title word and a PDF-only word both find the thesis, the author facet groups it, the three dropped items are absent, and `community` and `collection` hold names. Its `README.md` has the commands.

---

## REST API

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v2/catalog/source` | List sources |
| `POST` | `/api/v2/catalog/source` | Create a source (`400` with the reason if the manifest cannot run) |
| `PUT` | `/api/v2/catalog/source/{id}` | Update a source |
| `DELETE` | `/api/v2/catalog/source/{id}` | Delete a source |
| `GET` | `/api/v2/catalog/source/{id}/indexAll` | Index the source now. Answers at once with `{"status": "sent"}`; `409` (`already running`) while a run of the source is in progress, `404` for an unknown id. Poll [run state](/docs/rest-api/#run-state) to know when it ends |
| `GET` | `/api/v2/catalog/source/export` | Export every source as JSON (without secrets) |
| `POST` | `/api/v2/catalog/source/import` | Import sources from a JSON export (multipart `file`): a JSON array of sources, or an object with a `sources` array. Each source is upserted by name. An upload that does not parse, is neither shape, or holds no catalog source answers `400` and imports nothing |

An import file can carry `jsonApiManifest` (an object) and `jsonApiSecrets` (an object) for each source, so a first-boot provisioning file can bring its keys.
