# Dumont — Roadmap

Executable backlog in tracks. Each task has an objective, the touch points in the
code, and a "done" criterion. The positioning that motivates these tracks lives in
[STRATEGY.md](STRATEGY.md).

Legend: `[ ]` pending. Each task has a **stable ID** (`D##`); IDs are never reused.
A task that requires another done (or at least partial) first carries an
**`↳ Depends on:`** line; tasks without it have no hard prerequisite. The inverse
relations (what a task *enables*) live in the task text.

> **Origin.** This track is driven by the **cursarei → Viglet** migration (cursarei
> `docs/roadmap/ROADMAP.md`, track `V##`, task **V05** "Crawler → Dumont"). The
> indexing/search-side counterparts are in **Turing** (`turing/2026.1/docs`,
> **Block R** + `IMPROVEMENTS.md` §XIX). cursarei is the reference workload:
> 120+ Brazilian university catalogs, ~4,000 courses.

> **Grounding contract** (applies to every task that produces a document): publish a
> field **only when the source declares it** — an absent field is *omitted from the
> `TurSNJobItem`*, never sent as `""`. Empty strings pollute facets and break
> downstream "field present?" logic. Dumont never invents a value to fill a schema.

---

## Track B — Web-crawler hardening (real-world sources)

> **Objective**: close the gaps that make the current `DumWCPluginProcess` fail on
> ordinary non-English, JS-rendered or rate-limited sites — independent of cursarei.

> **Shipped (see [CHANGELOG.md](CHANGELOG.md)):** **D05** Charset auto-detect
> (HTTP `Content-Type` header / `<meta charset>` / BOM → UTF-8 default; enables D07) ·
> **D06** Sitemap & robots awareness (robots.txt → sitemap entry-point discovery +
> capped `Crawl-delay` / per-source request delay; enables D08, D12) · **D07** Pluggable
> fetcher SPI (`DumWCFetcher` seam + per-source selection + UA strategy + adaptive
> 429/403 back-off; enables D11, pairs with D12) · **D08** Bounded parallel crawl per
> source (thread-safe queue + bounded worker pool, configurable cap; per-host delay
> floor preserved via a shared rate gate) · **D09** Safe-run policy + failure report
> (a zero-yield run keeps the previously indexed data; every run logs a per-source
> report of blocks / dead URLs / other failures) · **D12** Incremental fetch
> (HTTP-conditional re-crawl: persisted `ETag`/`Last-Modified` + conditional GETs →
> `304` skip; sitemap `<lastmod>` skip *before* fetch; skipped pages kept alive as
> unchanged through the existing pipeline).

This track has no remaining pending tasks.

## Track C — cursarei reference connector

> **Objective**: prove the framework on the real workload, and honor the migration's
> fallback/parity discipline. This is the bridge (sidecar) → native path from
> [STRATEGY.md](STRATEGY.md).

> **Shipped (see [CHANGELOG.md](CHANGELOG.md)):** **D10** Catalog bridge (sidecar) connector
> (`catalog-plugin` over the structured SPI — ingests already-normalized catalog JSON per
> institution over HTTP, grounding-safe, mandatory `title`/`url`; the bridge that takes the Turing
> search/RAG wins live while the Python engine stays the anti-WAF fallback) · **D11** Leg-by-leg
> native migration (per-source **parity gate** `DumParityGate` — count within tolerance + canonical-URL
> coverage vs the Python run; the shared SIGAA-federal recipe as the first leva; a catalog source flips
> sidecar→native only when the gate passes, hardest anti-bot sources stay on the sidecar).

This track has no remaining pending tasks.

## Track F — Enrichment & semantics (the differentiator)

> **Objective**: turn D04's enrichment hook from "one derived field" into the layer that
> makes Dumont a *data exchange* platform rather than a pipe — semantics, dedup and reusable
> normalization. All grounding-safe: enrichment may normalize / classify / derive, **never**
> fabricate a sourced attribute.

> **Shipped (see [CHANGELOG.md](CHANGELOG.md)):** **D17** Embedding-quality for structured content
> (field-role projection onto Turing's canonical embedding keys + RAG-status visibility) · **D18**
> Cross-source entity resolution & dedup (canonical-id merge, grounding-safe) · **D19** Reusable
> recipe & taxonomy library (versioned `TabularListing` recipes + canonical taxonomy maps applied by
> reference; a recipe/taxonomy bump re-applies to every bound source). D19 accelerates D11 and ties
> into D27.

This track has no remaining pending tasks.

## Track G — Connector convergence (loose-map connectors → structured SPI)

> **Objective**: the Track A/D/E/F machinery — grounding-by-construction (D03), dry-run
> preview (D14), field-coverage & drift (D15), enrichment (D04), provenance (D16) — only
> reaches sources built on the structured SPI. AEM, DB and Assets each already do
> "discover ids → extract per-item fields → publish" by hand, just without a declared
> schema or the typed `extract(id)` contract. Bring each **under the same SPI via a thin
> adapter** (schema derived from the connector's own field config + `discover()` over its id
> enumeration + `extract(id)` over its single-item fetch) so they inherit that whole surface
> **without a rewrite**. This *realizes* the existing non-goal ("the framework sits beside
> the AEM/CMS connectors under the same SPI") — it adapts, never replaces. The web crawler
> stays the generic link-spider the framework sits *above* and is deliberately not converted
> (its lightweight coverage signal shipped as D23); structured sites it serves migrate to D02
> strategies.

> **Shipped (see [CHANGELOG.md](CHANGELOG.md)):** **D23** Web-crawler coverage adapter (no
> conversion — the WC connector's declared `DumWCAttributeMapping` names treated as an implicit
> field set + per-page field-presence signal into the D15 history, plus a documented WC → D02
> migration path).

This track has no remaining pending tasks.

## Track H — AEM extraction model redesign (component-oriented, per-type, recipe-driven)

## Track J — Console surfaces move to bento chrome

## Track K — Frontend build and lint gates

## Track O — Structured sources over paged JSON APIs

## Track P — Connector run control

## Track Q — Builds from released dependencies

## Track R — API access and credential handling

## Track A — Structured-source connector framework

## Track S — The WordPress connector plugin

## Track T — Releases and links match what the site describes

- 📋 **D373** (deps: —) **The docs name Apache Tika 3.2.3 while the build uses Tika 4.2.0** — Developers and operators reading the architecture and developer guide look up an API and format behaviour two major versions old. → §LVIII.1

## Track U — Academic repositories as sources (DSpace, OAI-PMH)

- 📋 **D369** (deps: —) **A first OAI-PMH run that lists zero records (noRecordsMatch) ends as success with no warning and stores the watermark** — A broken repository looks harvested, and on Solr or Elasticsearch, which cannot report an inventory, items older than the watermark are then never listed. → §LVII.1

## Track D — Adoption & authoring

## Track V — Document text extraction for downstream processing

- ⏳ **D357** (deps: —) **The assets connector OCRs every embedded image in every PDF, including born-digital pages that already have text** — Tesseract language, render DPI, the AUTO thresholds and inline-image OCR are still global, not settable per source. → §LIII.2

## Track W — Enrichment by external services

- 📋 **D358** (deps: D370) **A DumEnricher must answer synchronously, so a slow external enrichment holds the run on every record** — Document classification with OCR and model calls takes seconds to minutes per file, which a crawl cannot wait for record by record. → §LIV.1
- 📋 **D370** (deps: —) **Enrichers run on the serial publish thread, so a slow enricher serializes a run even when extraction is concurrent** — An enricher that calls a model or a remote service for a second per record makes a 10,000-record run take hours, whatever extractionConcurrency says. → §LIV.2

## Track X — Source configuration moves between instances

- 📋 **D363** (deps: —) **A source import can only add, so a file cannot overwrite the sources an instance already has** — Every import skips a source whose id or name exists, so making an environment match a file means deleting sources by hand first. → §LVI.1
- 📋 **D364** (deps: D363) **No source API can say what an import would create, overwrite or remove before it writes** — A replacing import deletes what the file does not name, and the console cannot warn about it without a preview. → §LVI.2
- 📋 **D365** (deps: —) **The DB, web-crawler and assets imports and the console's Import ZIP refuse a plain JSON file** — Only the AEM import reads a .json since D360, so the export.json the others write must be zipped again before it can go back in. → §LVI.3
- 📋 **D366** (deps: D363, D364, D365, D367, D368) **The source lists offer overlapping imports, and none says which existing sources a file will replace** — An operator must guess between Import JSON, Import ZIP and a replacing import before picking a file. → §LVI.4
- 📋 **D367** (deps: D363) **No source import updates the sources a file names while keeping the others** — An import either skips what exists or replaces the whole set, so syncing a few sources deletes unrelated ones or needs deletions by hand. → §LVI.5
- 📋 **D368** (deps: —) **A source import answers 200 for a file it cannot read or that names no source, and imports nothing** — Every exchange process logs its error and every import endpoint returns 200, so a wrong file looks imported and nobody learns why nothing appeared. → §LVI.6
- 📋 **D371** (deps: D363) **The AEM plugin's JPA integration test cannot start, and the build never runs it** — DumAemSourceApiIT has no test configuration and no failsafe run, so a replacing import is never proven against a real repository before it ships. → §LVI.7
- 📋 **D372** (deps: —) **An imported source that omits localePaths, attributes or models fails the whole import with a NullPointerException** — A hand-written or trimmed source file is a normal input, and one missing list aborts every source after it. → §LVI.8

## Done when — D351

- **Evidence and boundary are verified** Re-read the cited source and rendered routes,
  satisfy the acceptance checks in the design, and preserve technical identifiers and
  existing URLs.
- **The hub contract survives the change** Review full names, relevant light/dark and
  mobile layouts, and links to installation, documentation and the portfolio; retain the
  product-specific behavior.

## Done when — D357

- **An assets source sets its own OCR language, DPI, thresholds and inline images** The
  four fields round-trip through the source API, the console form, export and import,
  and a test reads each one back from the ParseContext that source's extraction builds;
  a source that sets none parses exactly as today.

## Non-goals (do NOT add as tasks)

- General-purpose open-web crawling at breadth (Scrapy/Playwright-farm scope). Dumont
  crawls **to feed Turing**; fidelity of structured sources is the goal, not coverage
  of the web.
- Any path that fabricates field values to satisfy a schema (violates the grounding
  contract).
- Replacing the AEM/CMS connectors — the structured-source framework sits beside them
  under the same SPI. (Restructuring a connector's *extraction/mapping* model under that SPI —
  Track G adapters, Track H's AEM redesign — is in-scope; ripping out its crawl/auth/delta/
  navigator is not.)
- **AI-assisted authoring that auto-publishes or guesses (D13).** Inference drafts a
  manifest a human confirms; it never indexes on its own and never fills a field it could
  not ground.
- **Enrichment that fabricates (Track F).** Embeddings, entity resolution and taxonomy
  normalization run as enrichment over sourced data — they may derive or merge, never
  invent a sourced attribute.
