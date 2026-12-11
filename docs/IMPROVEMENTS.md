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

## LV Source configuration moves between instances

Moving a set of sources from one Dumont instance to another (development to production,
or seeding a new install through the first-start import of export/*.json) is today a mix
of per-source downloads, hand-edited files and API calls. These lines close the path
from the console's export to a working import, and keep a source name from breaking the
run it keys.

## LVI Replacing every source from one file

Four lines that let an operator make an instance's sources match one exported file, with
a warning before anything is overwritten or removed.

## LVII Academic repositories as sources (DSpace, OAI-PMH)

## LVIII Releases and links match what the site describes

## LIX Academic repositories as sources (DSpace, OAI-PMH)

## LX Academic repositories as sources (DSpace, OAI-PMH)

### LX.1 Every run start goes through the run service and reports its state (D379)

A script starts a catalog source (DSpace profile, D314, D378) with `GET
/api/v2/catalog/source/{id}/indexAll`, which answers at once, then must know when the
run is over.

Finished runs are already reported: `GET /api/v2/connector/monitoring/indexing/stats/
{source}` returns start, end, document count, `partial`, notes and warnings. It answered
empty here because the run never reached `DumConnectorRunService`. Each plugin's own
`/{id}/indexAll` calls `plugin.indexAll` directly: catalog (`DumCatalogIndexer`), AEM,
DB and Assets alike. So that start takes no run lock (a second call runs the source
twice, what D124 and D128 closed for `index/{name}/all`) and no `trackIndexingStart`, so
`completeIndexingStats` writes no row. And no endpoint reads `isProcessing`, so a run in
progress looks like no run at all.

Polling the site's document count instead stopped at 50 of 247: batches of 50 keep it
still for minutes.

Expected:
- every plugin's `/{id}/indexAll` (and reindex where it exists) starts through
  `DumConnectorRunService`: 409 with the `already running` body while a run holds the
  source, 200 with the shared `status` body otherwise (today's empty body becomes one,
  which no caller can have depended on);
- `GET /api/v2/connector/run/{source}`: `running` or `idle`, the current run's start,
  and the last finished stats row, counts only where the loop already keeps them.

Tests: a second start while one runs answers 409 for each plugin API; a run started
through the catalog API leaves a stats row; the run endpoint reads `running`, then
`idle` with the row the fixture's item count matches.

### LX.2 Structured fields carry facet labels per locale (D380)

A DSpace source (D314, D378) on a pt_BR SN site provisions `advisors`, `community` and
its other facets (D340), and the widget titles them "Advisors", "Community": the field
exts carry no `facetLocales` and no `facetName`, so Turing falls back to the name.

Turing's side exists: `TurSNJobAttributeSpec.facetName` (a `default` key plus one per
locale) travels in the manifest, and `TurSNFieldProvisioner` writes it as `facetLocales`
when it creates a field. The gap is Dumont's: `DumStructuredField` has no labels and
`toAttributeSpec()` sends no `facetName`.

Expected:
- `DumStructuredField` carries `labels` (locale to text), sent as `facetName`, for
  every structured source;
- the DSpace and Dublin Core profiles ship en_US and pt_BR labels, and a source's JSON
  manifest can declare or override `labels` per field;
- a locale key is validated in Dumont (`pt-BR` refused, naming `pt_BR`).

Dumont does not ask for `convergeFields`, so labels land when a field is created and an
operator's label is never overwritten. An existing field stays unlabelled until Turing
T1469 lets a manifest fill only missing labels; Dumont sends that flag once it exists.

`DumJobItemChecksum` hashes `facetName`, so the first run after the change resends every
document of those sources once; the release note says so.

Tests: provision the DSpace profile on a new pt_BR site and read "Orientação" in the
widget; a JSON label overrides the profile's; a bad locale key is refused.
