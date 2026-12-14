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

## LXI Academic repositories as sources (DSpace, OAI-PMH)

## LXII OCR wherever a connector reads a file

### LXII.1 Tesseract in the published image (D383)

**Where it happened.** An education site indexes its institutional repository through
Dumont into Turing, and part of that archive is scanned paper: a newspaper clipping, a
letter, with no text layer. The connector docs promise OCR for images and scanned PDF
pages ("requires Tesseract"), and `DumFileUtils` sets `TesseractOCRConfig` with the
per-page AUTO strategy (D357).

**What happens.** The published image never installs Tesseract. The runtime stage is
`eclipse-temurin:21-jre` with nothing added, so Tika finds no `tesseract` binary, the
OCR parser stays off, and a scanned page comes back as `PageSource.NONE` with no error
and no run-record note. A source set to `por+eng` in its OCR card has no language data
to load either.

**What the image should do.** Install `tesseract-ocr` with the language data the docs
name, at least `tesseract-ocr-eng` and `tesseract-ocr-por`, in the runtime stage of
`Dockerfile` and of `Dockerfile.local`, the host-built image that mirrors it, with
`--no-install-recommends` and the apt lists removed. Add a startup log line saying
whether OCR is available and which languages are installed, so a container without it
says so instead of skipping pages silently. The connectors docs' OCR section should say
that the image ships it.

**Workaround.** None in the consumer: it waits on this line (the consumer's FI167).

**Done when** a scanned one-page PDF read by an assets source inside the published image
comes back with text and the run record carries the "OCR ran on 1 page(s)" note.

### LXII.2 OCR on repository sources (D384)

**Where it happened.** An education site harvests its DSpace repository through Dumont
(Track U). Two of five items in one community have no TEXT bundle: they are scans of
paper, so only OCR of the original bitstream brings their words to search.

**What happens.** The repository path reads a record's PDF through
`DumHttpOaiPmhFullTextFetcher` and a DSpace bitstream through `DumHttpDSpaceRest`
(D315), both with a plain `DumTextExtractor` and no OCR configuration; only the assets
plugin adds OCR (`DumOcrSettings`, D357). A scanned item is indexed with metadata and no
body, and the run record says nothing about it.

**What the product should do.**
- Give repository sources the OCR settings the assets sources have, off by default, with
  `DumOcrSettings` moved beside `DumTextExtractor` in connector-commons, which then needs
  `tika-parser-ocr-module` (it has only PDF and text). Each fetcher is one bean, so a
  source's settings ride the per-call `ParseContext`.
- Read the bitstream with the per-page AUTO strategy, so a page with a text layer is never
  OCR'd, and keep the page number of OCR'd text for citations.
- Put the "OCR ran on N page(s)" note in the run record, plus a count of items whose text
  came back empty.

**Depends on** D383. **Workaround:** none; the consumer's FI167 waits on this line.

**Done when** a DSpace source with OCR on, fed a scanned PDF with no TEXT bundle,
indexes the item with its OCR'd text and the run record counts the pages.

### LXII.4 A run that dies on an Error (D385)

**Where it happened.** The run in D386: `DumConnectorRunLauncher.launch` threw a
`NoClassDefFoundError`, which `SimpleAsyncUncaughtExceptionHandler` logged and dropped.

**What happens.** `GET /api/v2/connector/run/{source}` keeps answering `state: running`
with the run's `startedAt` and `lastRun: null` minutes later. The run never finishes, so
no run record is written, and the next `indexAll` for that source is refused with 409
while the source is held. Only a restart releases it.
`DumConnectorRunService.startIndexAllInBackground` catches `RuntimeException` alone, so
an `Error` skips `finishProcessing(source)`.

**What the product should do.**
- Release the source's hold in a `finally` around `plugin.indexAll(source)`, whatever it
  throws, `Error` included.
- Write a failed run record carrying the throwable's class and message, so the run endpoint
  answers `idle` with a `lastRun` whose warning names what went wrong.

**Workaround.** None needed by the consumer; met while proving D383.

**Done when** a runnable that throws `NoClassDefFoundError` leaves the source idle, with
a failed run record naming the error, and the next `indexAll` is accepted.

### LXII.3 A plugin's parsers in the image (D386)

**Where it happened.** Proving D383 in the published image (the hung run that followed
is D385): an assets source with `contentField: "text"` and `ocrLanguage: "por+eng"` over
one scanned PDF. The run died at once with `NoClassDefFoundError:
org/apache/tika/parser/ocr/TesseractOCRConfig`, thrown from `DumFileUtils` inside
`DumConnectorRunLauncher.launch`.

**Why.** `assets-commons` declares `tika-parser-ocr-module`,
`tika-parser-microsoft-module` and `tika-parser-text-module`, but `assets-plugin`'s
shade keeps only `com.viglet.dumont:assets-commons:*`. The app jar carries `tika-core`
and the PDF module (from `connector-commons`) and nothing else, so
`/app/libs/assets-plugin.jar` (67 KB) reaches the image without the parsers its own code
calls. The image reads a file's name and metadata, but never its text: no OCR, no Word
or Excel. Unit tests pass because Maven puts the whole tree on their classpath.

**What the product should do.**
- Ship each plugin's own runtime dependencies into the image: either widen the shade (Tika
  modules plus their transitive jars, relocated where they clash with the app's) or copy the
  plugin's dependency jars into `/app/libs` beside it. Decide once for every plugin (D91).
- Add an image smoke test: start the built image and parse a DOCX and a scanned PDF through
  an assets source, so a class missing at runtime fails the build and not a user's run.

**Workaround.** None; the consumer's FI167 waits on this line through D384.

**Done when** the published image indexes a DOCX's text and a scanned PDF's OCR'd text
from an assets source.
