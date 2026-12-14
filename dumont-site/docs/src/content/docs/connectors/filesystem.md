---
title: "FileSystem Connector"
description: "Index files from local and network directories: text extraction with Apache Tika, OCR, metadata mapping, and standalone CLI mode."
---

The FileSystem Connector walks a directory tree, extracts text and metadata from files using Apache Tika, and indexes everything as searchable documents. It supports PDFs, Word documents, spreadsheets, presentations, plain text, HTML, and images (with OCR).

---

## How It Works

```mermaid
%%{init: {'theme': 'base', 'themeVariables': {'fontSize': '13px', 'primaryColor': '#fff', 'primaryBorderColor': '#c0c0c0', 'lineColor': '#888', 'textColor': '#333'}}}%%
graph TD
    DIR["📁 Source Directory"] --> WALK["🔍 Walk Directory Tree\n(recursive visitor)"]
    WALK --> FILE["📄 Read File"]
    FILE --> TIKA["📋 Extract Text\n(Apache Tika)"]
    TIKA --> META["🏷️ Extract Metadata\n(size, date, extension)"]
    META --> ITEM["📦 Create Job Item"]
    ITEM --> PIPE["📨 Submit to Pipeline"]
    PIPE --> MORE{"More files?"}
    MORE -->|Yes| WALK
    MORE -->|No| DONE["✅ Finish & Flush"]

    classDef blue fill:#dbeafe,stroke:#4A90D9,stroke-width:2px,color:#1a1a1a
    classDef green fill:#dcfce7,stroke:#50B86C,stroke-width:2px,color:#1a1a1a
    classDef purple fill:#ede9fe,stroke:#9B6EC5,stroke-width:2px,color:#1a1a1a
    classDef amber fill:#fef3c7,stroke:#E8A838,stroke-width:2px,color:#1a1a1a

    class DIR,WALK blue
    class FILE,TIKA,META purple
    class ITEM,PIPE amber
    class MORE,DONE green
```

1. Start at the configured **source directory**
2. Recursively traverse all subdirectories
3. For each file, extract text content using **Apache Tika**
4. Collect file metadata (size, modification date, extension, MIME type)
5. Create a Job Item with the extracted content and metadata
6. Submit to the pipeline in configurable batches
7. Repeat until all files are processed

---

## Key Features

| Feature | Description |
|---|---|
| **Recursive traversal** | Walks the full directory tree using Java's file visitor pattern |
| **Apache Tika integration** | Text extraction from 1000+ file formats |
| **OCR support** | Extract text from images and scanned PDFs (requires Tesseract) |
| **File metadata** | Captures file size, extension, modification date, and MIME type |
| **Prefix replacement** | Replace file path prefixes with custom URLs (e.g., replace local path with a web URL) |
| **Standalone CLI** | Run imports from the command line independently |
| **Configurable batch size** | Control memory usage with chunk-based processing |

---

## Supported File Formats

Apache Tika supports text extraction from a broad range of formats:

| Category | Formats |
|---|---|
| **Documents** | PDF, DOCX, DOC, ODT, RTF, EPUB |
| **Spreadsheets** | XLSX, XLS, ODS, CSV |
| **Presentations** | PPTX, PPT, ODP |
| **Web / Markup** | HTML, XHTML, XML |
| **Plain text** | TXT, LOG, Markdown |
| **Email** | EML, MSG, MBOX |
| **Images (with OCR)** | PNG, JPEG, TIFF, BMP, GIF |

Files that Tika cannot extract text from are silently skipped.

Two caps keep one runaway file from exhausting memory: a file larger than 100 MiB is not parsed, and text past ten million characters is cut there. Either way the file is still indexed with its name, path and metadata.

### OCR on PDF pages

OCR needs [Tesseract](https://tesseract-ocr.github.io/) installed on the machine that runs the connector. The Docker image ships it with English (`eng`) and Portuguese (`por`) language data; a standalone install needs it installed separately. At startup the connector logs which it found: `OCR available: Tesseract with languages [eng, osd, por]`, or a warning starting `OCR unavailable` when there is no `tesseract` binary on the path, in which case images and scanned pages are indexed without their text. With it, a PDF is read page by page:

- A page with a text layer, the usual case for a PDF exported from a word processor, is read from that layer and not OCR'd.
- A page with no text layer, or one whose text is too short or unreadable (a scanned page), is rendered and OCR'd as a whole page.
- Images placed inside a page (a logo, a signature, a stamp) are not OCR'd on their own, unless the source turns on **OCR images inside pages** (see below).

When a run OCR'd any page, its run record carries a note such as `OCR ran on 12 page(s) in 3 file(s)`, so you can see what OCR cost on that run.

Each assets source can change these defaults in the **OCR** card of its **Advanced** tab. A field left empty keeps the default:

| Setting | Default | What it does |
|---------|---------|--------------|
| **Language** | `eng` | Tesseract language codes joined by `+`, e.g. `por+eng`. Each language's data must be installed with Tesseract. |
| **Render DPI** | chosen by Tika | The resolution a page is rendered at before OCR, from 72 to 1200. Higher reads small print better and takes longer. |
| **Minimum characters per page** | 10 | A page with fewer text-layer characters than this is OCR'd. |
| **Maximum unmapped characters per page** | 10 | A page with more characters that do not map to Unicode than this is OCR'd. |
| **OCR images inside pages** | off | Also OCR every image placed in a PDF page, for documents whose text lives only in pictures beside a text layer. A logo or stamp is OCR'd too, so a run takes longer. |

A value out of range, such as a DPI of 5000 or a language with characters other than letters, `_` and `+`, is refused when the source is saved, with a message naming it. The settings travel with the source's export and import. Database sources that index files from a path column always read them with the defaults.

#### OCR and memory

Rendering a scanned page for Tesseract holds its image in the Java heap, so OCR needs more memory than reading text layers. The connector sizes two limits to the heap it was started with:

- **A document in memory**: at most a sixteenth of the heap, between 16 and 128 MiB, of a PDF is kept in memory while it is read. The rest goes to a temporary file.
- **A page image**: a page whose rendered image would be larger than a twenty-fourth of the heap in pixels, between 10 and 100 million, is skipped and adds no text. With the Docker image's default of `-Xmx512m` that is about 22 million pixels, which holds an A3 scan at 300 DPI.

If a file still runs out of memory, the connector indexes it without its text and goes on to the next file. The run record names it, for example `1 file(s) ran out of memory reading their text and were indexed without it: /data/scans/map.pdf; raise the heap or lower the OCR DPI`. Up to ten files are named, and any beyond that are counted.

When that happens, raise the heap with `JAVA_OPTS` (for example `-Xmx2g`) or lower the source's **Render DPI**. A source that extracts several files at once needs that much heap for each one.

---

## CLI Parameters

| Parameter | Required | Default | Description |
|---|---|---|---|
| `--source-dir` / `-d` | Yes | n/a | Root directory to scan |
| `--server` / `-s` | Yes | n/a | Viglet Dumont server URL |
| `--api-key` / `-a` | Yes | n/a | API key for authentication |
| `--site` | Yes | n/a | Target Semantic Navigation Site name |
| `--type` / `-t` | No | `Static File` | Content type label for all documents |
| `--locale` | No | `en_US` | Default locale |
| `--chunk` / `-z` | No | `100` | Batch size |
| `--file-size-field` | No | n/a | Field name to store file size |
| `--file-extension-field` | No | n/a | Field name to store file extension |
| `--prefix-from-replace` | No | n/a | Path prefix to replace (e.g., `/mnt/docs`) |
| `--prefix-to-replace` | No | n/a | Replacement prefix (e.g., `https://docs.example.com`) |

---

## Example: Indexing a Document Repository

```bash
java -cp dumont-fs.jar com.viglet.dumont.filesystem.DumFSImportTool \
  --source-dir /mnt/shared/documents \
  --server http://localhost:2720 \
  --api-key your-api-key \
  --site InternalDocs \
  --locale en_US \
  --chunk 50 \
  --file-size-field fileSize \
  --file-extension-field fileExtension \
  --prefix-from-replace /mnt/shared/documents \
  --prefix-to-replace https://intranet.example.com/docs
```

This will:
1. Scan all files under `/mnt/shared/documents` recursively
2. Extract text from each file using Apache Tika
3. Replace the local path with a web URL for each document
4. Index everything into the `InternalDocs` SN Site
5. Store file size and extension as searchable/facetable fields

---

## Path Prefix Replacement

The `--prefix-from-replace` and `--prefix-to-replace` parameters transform file paths into web-accessible URLs. This is essential when the files are served by a web server:

| Local Path | After Replacement |
|---|---|
| `/mnt/shared/documents/reports/q1-2026.pdf` | `https://intranet.example.com/docs/reports/q1-2026.pdf` |
| `/mnt/shared/documents/policies/security.docx` | `https://intranet.example.com/docs/policies/security.docx` |

The transformed path becomes the document's **URL** field in the search index, allowing users to click through from search results to the actual file.

---

