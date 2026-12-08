# Dumont — Improvements & design rationale

> **What this file is:** the *design rationale* (the what & why) for **unshipped**
> Dumont work — the spec behind each backlog item. It is one of the roadmap
> documents; keep them in sync:
>
> | File | Holds | One line per |
> |---|---|---|
> | [ROADMAP.md](ROADMAP.md) | **Task status** (single source of truth) — `D##` backlog | task |
> | [STRATEGY.md](STRATEGY.md) | Positioning, moat, the bets, non-goals | — |
> | **IMPROVEMENTS.md** (this file) | Design rationale for active `D##` tasks | — |
>
> **Founding rule:** once a task ships, its detail is removed from here — `git log`
> is the authoritative history. Do not re-accrete shipped implementation reports.

**Status legend** (status itself lives in ROADMAP.md): ⏳ partial · 📋 designed · 💭 idea.

**Cross-references** use paths from the repo root; linked code may have moved —
verify against `git ls-files` before acting. This track is cross-repo: the demands
originate from the **cursarei → Viglet** migration and pair with Turing **Block R**
(`turing/2026.1/docs/IMPROVEMENTS.md` §XIX). See [DOCS_INDEX.md](DOCS_INDEX.md).

## Table of contents

- [I. The second bet — adoption & trust on top of ingestion](#i-the-second-bet--adoption--trust-on-top-of-ingestion)
- [IX. Cross-cutting decisions & restrictions](#ix-cross-cutting-decisions--restrictions)

---

## I. The second bet — adoption & trust on top of ingestion

The roadmap's first bet (Tracks A–C) is **ingestion fidelity**: a structured-source
SPI, declarative strategies, schema-as-code grounding, crawler hardening and the
cursarei sidecar→native path. That bet answers *"can Dumont extract this source
correctly?"*.

It does **not** answer the two questions that actually gate value once the framework
exists:

1. **Adoption** — *"how cheaply can someone stand up a new source?"* A declarative
   manifest is only cheap if producing it is cheap. Today that still means a developer
   reading HTML and writing selectors. → **Track D** (D13 AI-assisted inference, D14
   dry-run preview).
2. **Trust** — *"can I rely on what came out, and prove where it came from?"* A
   connector that silently drops fields when a catalog changes layout, with no
   provenance on what it published, is not safe to feed a RAG answer. → **Track E**
   (D15 drift monitoring, D16 provenance).

Track F (semantics — embeddings, entity resolution, reusable taxonomy) is the
**differentiator** that turns the result from "a pipe" into the *Data Exchange*
platform the product name claims: it doesn't just move documents, it makes them
semantically richer and de-duplicated on the way through.

The ordering is deliberate. Tracks A–C are prerequisites; D13/D14 (AI-assisted inference +
dry-run preview) opened the adoption layer, D15 (field-coverage & drift monitoring) made
partial degradation visible and the sidecar→native parity gate (D11) measurable rather than
manual, and D16 (field-level provenance) made every published field traceable — all shipped,
completing the trust track. Track F (semantics) follows the RAG maturity on the Turing side.

### I.3 A consistent visual contract with viglet.org (D351)

Surfaces and chips landed (hero, page hero, AEM band, CTA, flow panel, nav and docs
metadata). Left: the tokens and fonts.

dumont-site does not depend on @viglet/viglet-design-system. Its tokens.css already
aliases the shadcn names (--background, --primary, --ring, ...) onto --vg-*, so
src/tokens.css becomes an import plus Dumont's keys: --vg-primary-base and -dark with
their foregrounds, --vg-accent-from/-to/-text/-text-dark and the --vg-brand set, all
teal; the hand-made green-grey neutrals go, so the ground is the hub's. fonts.css brings
Inter for UI and Plus Jakarta Sans as --font-brand on h1/h2, as viglet.org sets them;
JetBrains Mono is not bundled and keeps its Google Fonts link. Docs read the same file
through customCss, so they follow with no second edit. Use tokens.css and fonts.css, not
the ./styles Tailwind bundle, which overrides arbitrary responsive utilities.

Blocked on install (2026-11-09): pnpm add in dumont-site fails with
ERR_PNPM_EXOTIC_SUBDEP. xlsx is a required peer of the design system, and the workspace
overrides xlsx to the SheetJS CDN tarball (D134), which blockExoticSubdeps refuses for a
package that does not declare it. dumont-react declares that tarball directly. Do not
relax blockExoticSubdeps and do not add xlsx to a site that never uses it: the fix is
the design system listing xlsx under peerDependenciesMeta as optional, as it already
does for @resvg/resvg-js and react-router-dom.

Acceptance: compare home, one solution page, a feature page, docs overview and article
at 390/768/1440 pixels, light/dark and reduced motion. Preserve real demos, code
examples, contrast, keyboard focus and original URLs. No framework migration or forced
orange product branding.

## IX. Cross-cutting decisions & restrictions

These constrain every task above:

- **Grounding is non-negotiable, everywhere.** Inference (D13), enrichment, embeddings
  and entity-merge (Track F) may omit, normalize, classify, derive or merge — they may
  **never** fabricate a sourced attribute or fill an absent field with a placeholder.
- **Reuse Turing's LLM surface; do not re-wire models in Dumont.** D13 and the D04/D17
  LLM paths all go through `RestClient` → `TurSummaryAPI` / `ChatModel`, inheriting
  Turing's cache and Global Settings (`llmCacheEnabled`, `llmCacheTtlMs`,
  `llmCacheRegenerate`).
- **The web crawler stays usable unchanged.** Every Track A/D/E/F capability sits *above*
  or *beside* `DumWCPluginProcess` under the same `DumConnectorPlugin` SPI — not a rewrite
  of it.
- **No auto-publish from a model.** Anything an LLM proposes is a draft a human confirms.
- **Additive state, not migrations of meaning.** Conditional-fetch validators (D12),
  coverage history (D15) and provenance (D16) are new state alongside existing checksum
  state — they do not change what a "document" is.

## XLI Structured sources over paged JSON APIs

## XLII Web-crawler hardening (real-world sources)

## XLIII Connector run control

## XLIV Frontend build and lint gates

## XLV Builds from released dependencies

A clean checkout of any Dumont branch must compile from the versions its pom names, as
released on Maven Central, with no sibling Turing checkout or locally installed
snapshot. Downstream images (dumont-ce, viglet.cloud's per-tenant Dumonts) build exactly
that way.

## XLVI API access and credential handling

Who can call the connector API, and what it hands back. The key filter and the security
chain both exempt a small set of probe routes; each exemption is a promise that the
route returns nothing a caller could use to act as Dumont.

## XLVII Adoption & authoring

## XLIX The WordPress connector plugin

## L The documentation area

The end-user documentation moves from vigletdocs into this repository, as an Astro +
Starlight area of dumont-site served at dumont.viglet.org/docs, themed from the design
system, and docs.viglet.org/dumont later redirects to it.

## LI Releases and links match what the site describes

Filed from the portfolio review of 2026-10-30 (visibility repo, estrategia/portfolio.md
and produtos/dumont.md): the release, the names on the files and the links in the README
trail the site and the 2026.3 line.

## LII Academic repositories as sources (DSpace, OAI-PMH)

## LIII Document text extraction for downstream processing

Consumers that classify documents or extract fields from them need text page by page and
OCR spent only where a page has no text layer.

### LIII.1 Text extraction loses page boundaries (D356)

Met while designing a document classification service that receives files through the
assets connector and needs text page by page. Search has the same need: a hit that cites
the page it was found on.

`DumTextExtractor.extract(...)` (connector-commons, D315) returns one `Extraction` whose
`text` is the whole document as a single string from Tika's `BodyContentHandler`. Page
boundaries are gone by then, so a consumer cannot:

- send only the first pages of a long contract to a classifier;
- cite the page a value was read from, which grounding a field requires;
- run OCR only on the pages that have no text layer (see the OCR line in this track);
- report per-page outcome (text layer, OCR'd, empty, failed).

Expected: an opt-in page mode, e.g. `extractPages(Path)` returning `List<Page>(number,
text, source = TEXT_LAYER | OCR | NONE, ocrConfidence)` plus the document-level
`Outcome`. Tika's PDF parser already emits a `<div class="page">` per page through the
XHTML SAX stream, so a page-aware content handler can split there; Office formats can
stay a single page. The current `extract` stays as it is for indexing.

OCR text must land in its page. Today `DumFileUtils` (assets-commons, ~150-173) collects
each embedded image's OCR through its own `EmbeddedDocumentExtractor` and puts it ahead
of the body, so page mode takes OCR from Tika's page strategy (D357), not from that
collector.

No workaround written yet: the consumer waits on this line rather than parse PDFs with
its own PDFBox copy.

### LIII.2 OCR is not decided per page (D357)

Met while designing a document classification service that reads large folders of
contracts and invoices through the assets connector.

`DumFileUtils.configure(ParseContext)` (assets-commons) sets
`PDFParserConfig.setExtractInlineImages(true)` and a default `TesseractOCRConfig` for
every parse. Every image embedded in every PDF is OCR'd: logos, signatures and stamps in
a born-digital contract, although the page already has a text layer. On a bulk run OCR
dominates the time per document.

Build:

- OCR decided per page with Tika's PDF OCR strategy `AUTO` (a page is OCR'd only when its
  text layer is short or mostly unmapped Unicode), thresholds configurable per source.
  This needs no page-aware handler, so it does not wait on D356;
- inline-image extraction off by default, on per source;
- Tesseract language (default stays `eng`) and render DPI configurable per source;
- the run record reports OCR'd pages, from Tika's `pdf:ocrPageCount` metadata.

Edges: the configuration is a static `EXTRACTOR` today, also used by the DB connector's
file fields (`DumDbRowMapper`), so per-source settings must reach both callers. Turning
inline images off drops text that was only OCR'd from a diagram in a born-digital page:
a test states it, and the assets docs page says how to turn it back on.
`DumFileUtils.documentToText` parses the upload twice (~201-202); fix it here.

Tests: a born-digital PDF with a logo runs zero OCR'd pages; a scanned PDF OCRs each
page; a mixed one OCRs only its scanned pages.

## LIV Enrichment by external services

Enrichers that hand a record to an external service, such as a document classifier, and
wait for its answer without holding the run.

### LIV.1 No asynchronous enrichment (D358)

Met while designing a document classification service that the assets connector is meant
to call for every new or changed file.

The natural hook is a `DumEnricher` in the `DumEnrichmentChain`: it runs after
extraction and before publish, and its contributions are grounded through the schema.
But `enrich(source, record)` is synchronous. Classifying a document can take minutes
(page OCR, several model calls, an escalation), which even D370's pool cannot absorb,
and a timeout publishes the document without its classification.

Build an asynchronous path:

- an enricher may answer "pending" with a correlation id instead of contributions;
- Dumont persists the pending record (or its id) and continues the run;
- the service calls back, or Dumont polls, with the contributions;
- Dumont merges them through the same schema-bound builder and publishes; the run record
  shows how many are pending and for how long;
- a record with no answer is published without the contributions after a configurable
  time, or held, per source.

Edges, as tests:

- a pending record is kept alive by the run's deindex sweep, as D104 keeps unchanged ids;
- pending state survives a restart;
- a re-run while a record is pending reuses its correlation id rather than submitting
  again;
- a callback for a record deleted since is dropped;
- the preview cannot wait, so it shows the record as pending.

No workaround written yet: the consumer waits on this line for its Dumont integration.

### LIV.2 Enrichment runs on the publish thread (D370)

`DumStructuredSourcePlugin.run` passes `enrichmentChain.apply(...)` inside the consumer
that `DumBoundedExtraction.extractEach` calls on its own thread (~384-388). D31 moved
`extract(id)` onto a bounded pool and kept the consumer serial so snapshot, coverage and
provenance capture stay single-threaded. Enrichment was left on that serial side, so an
enricher's latency adds up record by record: AEM extracts on a pool and still waits on
every enricher in turn.

Build: run the chain on the extraction worker, right after `extract(id)`, so the
consumer receives an enriched record and capture stays serial as D31 wants. A
per-enricher timeout, off by default as D34's is, drops that enricher's contributions
for the record and counts it in the run record. The preview (`DumStructuredPreviewer`)
keeps its own call.

Edges, as tests: an enricher that keeps per-run state must be safe across workers, and
`DumEnricher`'s javadoc says so; with `extractionConcurrency() == 1` the order and
output are unchanged; an enricher that throws still leaves the record unchanged; a
timed-out enricher does not fail the record.

This covers seconds per record. Minutes per record, waiting on an external service, is
D358.

## LV Source configuration moves between instances

Moving a set of sources from one Dumont instance to another (development to production,
or seeding a new install through the first-start import of export/*.json) is today a mix
of per-source downloads, hand-edited files and API calls. These lines close the path
from the console's export to a working import, and keep a source name from breaking the
run it keys.

## LVI Replacing every source from one file

Four lines that let an operator make an instance's sources match one exported file, with
a warning before anything is overwritten or removed.

### LVI.1 Import that replaces every source (D363)

Every source import (`POST /api/v2/{aem,db,wc,assets}/source/import`, the console's
Import ZIP from D362, and the first-start import) only adds. AEM skips a source whose id
or name exists (`isNewSource` in `DumAemExchangeProcess`); DB, web-crawler and assets
skip by id only (the `findById` filters in their exchange processes), so a same-name
source with another id is created twice. Nothing can make an instance's sources match a
file.

Port Dumont 2026.2 DU9 (`acf19185`) as it shipped, not as first designed: a `mode`
parameter, `add` (the default) and `replace`. In `replace` the file is the whole set for
that connector type: existing sources are deleted and the file's created, in one
transaction, so ids regenerate; indexing history is keyed by the source name, so it
stays attached. Matching and its outcome live in `DumSourceReplacePlan`,
`DumSourceImportMode` and `DumSourceImportException` (connector-commons `exchange`). A
name with whitespace (D361) refuses the whole file. The first-start import keeps `add`.

Edge the port must add: because DB, web-crawler and assets matched by id, an instance
may already hold two sources with one name, and `findByName` returns an `Optional`,
which throws on two. `replace` refuses such an instance with 400 naming the duplicates
rather than failing on the lookup.

Out of scope: the catalog import already upserts by name, and the EDS import keeps
adding by id.

### LVI.2 Dry run of a replacing import (D364)

D363's `replace` deletes every source the file does not name and overwrites the rest, so
the console has to say what a file will do before it does it, and today no endpoint can
answer that without writing.

Build: `POST .../import?mode=replace&dryRun=true` on each source API reads the file and
answers `{ "create": [names], "overwrite": [names], "remove": [names], "invalid":
[names] }` without touching the repository. It shares the matching code with the real
import, so the preview and the write cannot disagree about which source is which. A file
it cannot read answers 400 with the reason. Port Dumont 2026.2 DU10 (`1c89b928`): the
dry run reads the same `DumSourceReplacePlan` the write uses.

### LVI.3 Plain JSON for every source import (D365)

D360 made the AEM import read a plain `.json` (`importFromJsonUpload` in
`DumAemExchangeProcess`): the per-source file the console exports, or an `export.json`
taken out of its zip. The DB, web-crawler and assets `importFromMultipartFile` still
unzip whatever arrives, so a `.json` upload fails, and the console's Import ZIP
(`SourceArchiveInput` in `source-archive-actions.tsx`) only accepts `.zip`.

Build: the same `.json` branch in the three other exchange processes, and the archive
input accepting `.zip,.json`. Same `{ "sources": [...] }` shape as `export.json`. Port
Dumont 2026.2 DU11 (`5f411b7f`).

### LVI.4 One import that warns before replacing (D366)

The source lists (D362) offer Import ZIP, which adds and silently skips what exists, and
the AEM list also keeps Import JSON (parsed in the browser, creates only the file's
first source and duplicates an existing name). With D363 to D365 a third, replacing
import would join them. An operator should not have to know which one fits before
picking a file.

Build: one Import action per list (AEM, DB, web-crawler, and assets, which has no
archive actions yet) through `useSourceArchive` and `SourceArchiveMenuItems`. Picking a
zip or JSON runs the `replace` dry run (D364), which names removals as well; DU16
shipped it this way instead of the `merge` dry run first designed. With nothing to
overwrite it merges at once (D367) and reports how many were created (D368). Otherwise a
dialog lists the sources to create and, highlighted by name, the ones that will be
replaced, and asks to confirm. An unchecked option "Also delete the sources not in the
file (N)" switches the confirm to `replace` (D363) and lists those names in red. Invalid
names block the confirm. Import JSON and the separate Import ZIP leave the list menus;
the source page's own Import/Export JSON stays. Strings in en and pt, and a case in
`test/source-archive.test.tsx`. Port Dumont 2026.2 DU12 and DU16 (`2012a6c9`,
`426176a3`).

### LVI.5 Import that merges by name (D367)

The source imports have two modes once D363 lands: `add` skips every source whose id or
name exists, and `replace` makes the file the whole set, deleting what it does not name.
The common case sits between them: bring sources from another environment and update the
ones that already exist here, leaving the rest alone. Today that takes either a replace,
which deletes unrelated sources, or deleting the stale ones by hand before an add.

Build: a third mode, `merge`, on the AEM, DB, web-crawler and assets imports. A source
whose name matches one in the file is replaced by the file's version (deleted and
recreated under the same name, as D363 does; history is keyed by name); a new name is
created; an existing source the file does not name is kept. Same transaction and refusal
rules as `replace`: invalid names refuse the whole file before anything is written.
`dryRun=true` (D364) answers for `merge` too, with `remove` always empty, reusing
`DumSourceReplacePlan` so the preview and the write match by the same code.

Port Dumont 2026.2 DU14 (`87e427e5`).

### LVI.6 Imports refuse a file they cannot use (D368)

First filed as "the server imports ignore the JSON a source page exports for a single
source". Not true here: `exportSourceToJson` (`source-import-export.ts` ~247) already
writes `{ "sources": [...] }`, which every server import reads.

What is true is wider. All six `POST .../source/import` endpoints (AEM, DB, web-crawler,
assets, catalog, EDS) call the exchange process and return `ResponseEntity.ok()`. The
exchange processes catch parse errors and log them, and a JSON with no `sources` (or,
for catalog, not an array) maps to nothing. So an unreadable zip, a flat legacy file or
a source file of the wrong connector type all answer 200 and import nothing.

Build: port Dumont 2026.2 DU15 (`dac67020`). Each exchange process detects the upload's
shape by content, not extension: a zip, an `export.json` with `sources`, or a single
source object, wrapped as a one-source exchange. A JSON that is none of these, or a file
that does not parse, refuses with 400 naming the accepted shapes, in every mode
including the dry run. A successful import answers how many sources it created,
overwrote and skipped, which D366's report reads.

Catalog and EDS take the same refusal; their shapes stay their own (a bare array, an EDS
`export.json`).

### LVI.7 The AEM integration test runs in the build (D371)

`aem/aem-plugin/src/test/.../api/DumAemSourceApiIT.java` exists, but the plugin's
`pom.xml` declares no failsafe execution and the test has no Spring configuration to
start from, so it neither runs nor would start if it did. Unit tests mock the
repository, so nothing proves an import's delete-and-create against JPA.

Build: port Dumont 2026.2 DU13 (`bc6c4cbc`). A `DumAemTestConfiguration` the IT starts
from, failsafe in the AEM plugin's build so `mvn verify` runs it, and a case that
imports in `replace` mode (D363) against H2: the existing sources are gone, the file's
are present with their models and locale paths, and a file with an invalid name changes
nothing.

### LVI.8 Missing lists in an imported source (D372)

`DumAemExchangeProcess` iterates `getModels()` (~340), `getAttributes()` (~376) and
`getLocalePaths()` (~407) of each imported source without a null check, and
`DumWCExchangeProcess` does the same with `getAttributes()` (~247). A file that leaves a
list out, which a hand-written or trimmed file does, throws a `NullPointerException` and
the import stops there.

Build: port Dumont 2026.2 DU17 (`751b0d98`). The exchange beans read a missing list as
empty, so the getters never return null, and a test per bean imports a source with each
list left out.

## LVII Academic repositories as sources (DSpace, OAI-PMH)

### LVII.1 First OAI-PMH run with zero records (D369)

Seen from a consumer: a catalog source on a DSpace 9.2 repository (`oaiPmhProfile:
dspace`, full text on), first run through `GET /api/v2/catalog/source/{id}/indexAll`.
The run ended in a second, sent nothing, carried no note, and the row now holds an
`oaiPmhWatermark`.

The repository answered `noRecordsMatch` to every `ListRecords` while its REST API
listed items. On DSpace 7+ that means the OAI core was never filled (`dspace oai
import`).

`DumOaiPmhSource.harvest()` reads `noRecordsMatch` as an empty, complete harvest and
stores the watermark (DumOaiPmhSource.java ~495-513). Two costs:

- The run reads as success, so a broken repository looks harvested.
- Once fixed, the next run asks `from=` that day. On Viglet Turing this heals: the site
  holds nothing of the source, so the run lists everything (D341). On Solr and
  Elasticsearch, which report no inventory, older items are never listed.

Build: a harvest with no `from` (first run, a D341 list-everything run, or incremental
off) that lists zero records adds a run note and does not store the watermark. Under the
`dspace` profile the note names `dspace oai import`; with a REST URL configured it may
also give the REST item count. An incremental run (`from` set) that lists nothing stays
silent and keeps advancing.

No API reset is needed: with no watermark stored there is nothing to clear, and the PUT
already clears it when the binding changes.

Tests: zero records with no `from` gives a note and no watermark; the same with `from`
set advances it silently.
