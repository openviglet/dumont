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

### LX.2 An OAI-PMH or DSpace source overrides its profile's facet titles (D380)

The first half landed: `DumStructuredField` carries `labels` (validated, sent as
`facetName`), the DSpace and Dublin Core schemas title every facet in en_US and pt_BR
(`DumOaiPmhSource.titles`), and a JSON manifest field declares `labels`.

What is left: an OAI-PMH or DSpace catalog source takes its schema from the profile
(`DumOaiPmhSource.schema()` answers the static `SCHEMA` or `DumDSpaceProfile.SCHEMA`),
so a repository whose communities are, say, "Programas" cannot title `community` that
way, and a site in another language (es_ES) gets the English default.

Expected:
- `DumCatalogSource` carries `oaiPmhLabels`: field name to locale to title, stored as
  JSON beside the other `oaiPmh*` settings, accepted by `DumCatalogSourceRequest`, and
  carried by export and import (`DumCatalogExchangeProcess`);
- `DumOaiPmhSource` answers a schema with those titles merged over the profile's, per
  locale: a source's `pt_BR` replaces the profile's `pt_BR` and keeps its `en_US`;
- a label for a field the profile does not declare, or a bad locale key, refuses the
  save with the field or key named (`DumStructuredField` already validates keys);
- the console's OAI-PMH card gets an editor only if the API alone proves too hard to
  use; the API and import file come first.

The same rules as the first half hold: labels land when a field is created, never over
an operator's, and a change resends the source once (checksum).

Tests: a source label overrides the profile's in that locale and keeps the others; an
unknown field is refused; export then import keeps the labels.

### LX.3 An AEM run started by id goes through the run service (D381)

D379 routed the Catalog, Database and Assets `/{id}/indexAll` through
`DumConnectorRunService`. AEM's could not follow in the same change, because it runs a
different path: `DumAemSourceApi.sourceIndexAll` calls
`DumAemPluginProcess.indexAllByIdAsync`, which builds a legacy `IndexingCommand` and
runs it through `IndexingExecutor.executeExclusive`. That executor keeps its own lock
(`runningSources`), not the connector's, and D344's `recordFullRun` hangs off its
answer. `index/{name}/all` for the same source runs `DumAemPlugin.indexAll`, the
structured path, under the connector's lock.

So for an AEM source:
- a start by id and a start by name do not see each other's lock, so both can run at
  once;
- a run started by id tracks no start, so `stats/{source}` and `run/{source}` never show
  it;
- a start the executor skips as already running still answers `200`, with an empty body.

Expected: decide which of the two AEM paths is the full run. If the structured path is
(the console and the scheduler already use it), `/{id}/indexAll` resolves the source and
calls `DumConnectorRunStarter.startIndexAllInBackground` like the other connectors, and
`recordFullRun` moves to where that path ends a complete run. If the legacy path must
stay, `executeExclusive` takes the connector's lock and tracks the start instead of its
own set. Either way the answer is `{"status": "sent"}`, `409` and `404` as for the
others.

Tests: a start by id while a start by name runs answers `409`; a run by id leaves a
stats row; a full run by id still counts toward the once pattern's `onceTimes` (D344).
