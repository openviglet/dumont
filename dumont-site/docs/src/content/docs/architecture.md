---
title: "Viglet Dumont: Architecture Overview"
description: "System architecture of Viglet Dumont: components, data flows, internal modules, and technology stack."
sidebar:
  label: "Architecture Overview"
---

## Introduction

Viglet Dumont is a modular data extraction platform that runs connectors independently and delivers indexed documents to a search engine via an asynchronous message queue. It is designed as a companion application to Viglet Turing, but can also deliver content directly to Apache Solr or Elasticsearch.

---

## System Overview

The system has three layers: content sources on the left, the Viglet Dumont pipeline in the center, and search engines on the right.

![Viglet Dumont: High-Level Architecture](/docs/img/diagrams/dumont-architecture.svg)

Each numbered block is detailed in its own diagram below.

---

## ① Connectors: How Content Enters the Pipeline

Connectors extract content and feed it into the pipeline. They come in two forms: Java plugins and standalone CLI tools.

![Viglet Dumont: Connector Types](/docs/img/diagrams/dumont-connectors.svg)

| Type | Connectors | How they connect |
|---|---|---|
| **Java Plugins** | Web Crawler, AEM, Catalog & JSON API | Loaded into `dumont-connector.jar` via `-Dloader.path`, one plugin per JVM |
| **Standalone CLI** | Database, FileSystem | Separate JARs that connect to a running Viglet Dumont instance via REST API |

For details on each connector, see [Connectors Overview](/docs/connectors/overview/). WordPress is not a Viglet Dumont connector: the WordPress plugin is part of Viglet Turing and sends content to it directly ([Viglet Turing for WordPress](https://turing.viglet.org/docs/integrations/wordpress/)).

---

## ② Pipeline Engine: How Content Is Processed

Once a connector produces a Job Item, it passes through a multi-stage pipeline before reaching the search engine.

![Viglet Dumont: Pipeline Detail](/docs/img/diagrams/dumont-pipeline-detail.svg)

| Stage | Component | What it does |
|---|---|---|
| **①** | **Job Item** | A single document with fields, an action (INDEX / DELETE), and a locale |
| **②** | **Processing Strategies** | Priority chain: deindex (P10) → ignore rules (P20) → index new (P30) → reindex changed (P40) → skip unchanged (P50) |
| **③** | **Batch Processor + Queue** | Groups items into batches of 50, sends to Apache Artemis persistent queue |
| **④** | **Indexing Plugin** | Delivers to Viglet Turing (default), Apache Solr, or Elasticsearch |

The **Indexing DB** stores checksums and status for every processed document, enabling incremental indexing on subsequent runs.

For the conceptual explanation of each stage, see [Core Concepts, The Processing Pipeline](/docs/getting-started/core-concepts/#the-processing-pipeline).

---

## ③ Data Flow: Indexing Sequence

The complete sequence from content source to search engine:

![Viglet Dumont, Indexing Flow](/docs/img/diagrams/dumont-indexing-flow.svg)

---

## ④ Keeping the Index Honest

A pipeline that finished without error is not proof the index is right. A write can fail after the
ledger recorded it, a delete can be lost, and a run cut short can make content that was never read
look like content that was removed. Viglet Dumont treats both halves of that as first-class: it checks its
own work, and it refuses to delete on weak evidence.

| Mechanism | What it protects against |
|---|---|
| **Content audit** | Re-enumerates each source on a cron and files a record for anything never queued |
| **Index audit** | Compares source, ledger and index, and requeues documents that never landed or whose later write failed |
| **Orphan reports** | Documents left in the index after leaving the source are written into a dated report you approve, never deleted by the audit itself |
| **Safe finish** | A run that was interrupted, where too large a share of extractions failed, or that listed nothing at all after a run that indexed documents, finishes *standalone*: the previously indexed documents are preserved rather than swept |
| **Coverage & drift** | Per-field fill rates per run, with a warning when a field's coverage drops between runs: the signal of a layout or selector break |
| **Field provenance** | Every published field records the strategy and selector it came from, so a value can be traced instead of trusted |
| **Indexing log** | Every status a document passed through, attributed to the source and run that caused it, so a claim about what happened can be checked rather than believed |

The common rule is that removal is always the conservative branch. A pass that reports nothing, or
much less than it should, never becomes a mass de-index, and the one case where deletion is right
is routed through a report a human applies.

The same rule governs how these mechanisms *report*: a failure must never be readable as an
absence. An unreachable indexing log answers `503`, not an empty page; a log row that cannot be
parsed costs its own row and is counted in `unreadable`, rather than emptying the query; and the
log's `status` endpoint reports `configured` and `enabled` separately, so "someone set the flag"
and "the store answers" cannot be mistaken for each other.

It holds on the way in as well. A row the store refuses to accept is reported at `WARN` (once per
outage, with a count of what was lost and a line when writes resume) rather than dropped in
silence, so a history that reads short can be told from a connector that was quiet. Those warnings
are deliberately written to the file and the console rather than to the store being complained
about, which is what stops an outage from swallowing the notice of itself.

And it holds for the log that was never switched on. Reading the log and writing it are configured
by separate settings, so the status endpoint reports them separately: whether the store is
reachable, and whether an appender is attached that would accept a row. A log nothing is writing
says so, rather than presenting an empty history as a quiet one.

See [Content Audit configuration](/docs/configuration-reference/#content-audit), the
[orphan report endpoints](/docs/rest-api/#orphan-reports) and the
[Logging API](/docs/rest-api/#logging-api).

---

## Internal Module Structure

| Module | Package | Responsibility |
|---|---|---|
| **Connector Core** | `connector` | Plugin interface, session management, and REST API controllers |
| **Processing Strategies** | `connector/strategy` | Priority-based chain: index, re-index, de-index, ignore, or skip |
| **Batch Processor** | `connector/batch` | Thread-safe buffer that groups Job Items before queue delivery |
| **Message Queue** | `connector/queue` | JMS listener on Apache Artemis: delegates to indexing plugins |
| **Indexing Plugins** | `connector/indexing` | Output adapters: Viglet Turing, Apache Solr, Elasticsearch |
| **Web Crawler** | `web-crawler` | JSoup, URL filtering, authentication, locale detection |
| **Database** | `db` | JDBC queries, batch chunking, multi-database support |
| **FileSystem** | `filesystem` | Apache Tika text extraction, OCR, metadata mapping |
| **AEM** | `aem` | Author servlets (infinity.json, QueryBuilder) or publish delivery APIs (model.json), tags, delta tracking, custom extensions |
| **Catalog & JSON API** | `catalog` | Normalized catalog feeds, paged JSON APIs run from a manifest (paging, call budgets, incremental expiry), and OAI-PMH repositories, with a DSpace profile that completes each item from the DSpace REST API and full text that can OCR scanned PDFs |
| **Commons** | `commons` | Shared models, interfaces, utilities |
| **AEM Commons** | `aem-commons` | AEM extension interfaces, component extractors, content types and versioned recipes (published to Maven Central) |
| **DB Commons** | `db-commons` | DB extension interface (published to Maven Central) |
| **Console** | `dumont-react` | The web interface: React 19 + Vite, served by the connector and also mountable inside Viglet Turing |

---

## Console: two interfaces, both live

The console serves every screen at two addresses, and you can use either:

| Address | Interface |
|---|---|
| `/bento/integration/instance/{id}/…` | A fixed navigation rail, a hub per section, and a `⌘K` (`Ctrl+K`) command palette that jumps to any screen by name |
| `/admin/integration/instance/{id}/…` | The original interface: a collapsible sidebar |

Every screen that configures or monitors a connector answers at both: the six source
types and their detail forms, AI source inference, indexing rules, the indexing manager,
monitoring, indexing statistics, field coverage, double-check, orphan reports, plugins,
system information and AI insights. Nothing was removed from `/admin`; a bookmark or a
deep link into it keeps working.

The screens around the connector (sign-in, first-run setup, users, groups and roles, and
your own profile) are served from `/admin` only.

Both interfaces read the same REST API and show the same data, so switching between them
mid-task loses nothing.

---

## Technology Stack

| Layer | Technology | Notes |
|---|---|---|
| **Runtime** | Java 21 | Minimum supported version |
| **Framework** | Spring Boot 4 | JMS, caching, async, scheduling |
| **Message Broker** | Apache Artemis | Embedded, persistent queues |
| **Database** | H2 (dev) / PostgreSQL (prod) | Indexing state, checksums, config |
| **HTML Parsing** | JSoup | Web Crawler |
| **Text Extraction** | Apache Tika 4, Tesseract | FileSystem: PDF, DOCX, images (OCR). Repository sources: each record's full-text PDF, with OCR for scanned pages |
| **Search Clients** | Viglet Turing Java SDK, SolrJ 10, Elasticsearch Java client 9 | One active per deployment |
| **Build** | Apache Maven | Multi-module project |
| **Console** | React 19, Vite, Tailwind CSS v4 | Built into the connector's static resources |
| **Console components** | `@viglet/viglet-design-system` | Shared with Viglet Turing and Viglet Shio, so the three look like one product |

---

## Deployment Topologies

### Development

```
Viglet Dumont (H2 embedded + Artemis embedded)
    → Viglet Turing (http://localhost:2700)
```

### Production

```
Viglet Dumont + PostgreSQL
    → Viglet Turing + Apache Solr
```

### Direct Indexing (without Viglet Turing)

```
Viglet Dumont + PostgreSQL
    → Apache Solr (direct via SolrJ)
    → Elasticsearch (direct via ES Client)
```

---

## Related Pages

| Page | Description |
|---|---|
| [Core Concepts](/docs/getting-started/core-concepts/) | Pipeline stages, strategies, and change detection |
| [Connectors Overview](/docs/connectors/overview/) | All connectors and deployment types |
| [Indexing Plugins](/docs/indexing-plugins/) | Viglet Turing, Solr, Elasticsearch output targets |
| [Installation Guide](/docs/installation-guide/) | Setup with `-Dloader.path` and systemd |
| [Viglet Turing: Architecture](https://turing.viglet.org/docs/architecture-overview/) | Search-side architecture: indexing reception, search flow, and deployment topologies |
