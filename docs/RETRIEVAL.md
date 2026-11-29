# Ingestion and retrieval

[Documentation index](README.md) · [Development](DEVELOPMENT.md) · [Architecture](ARCHITECTURE.md)

This guide describes OpenVie's digital-document RAG implementation. OCR (scanned PDFs and standalone images) and ASR (audio and video) are **optional stages, off by default**.

## 1. Current model and storage stack

| Capability | Implementation | Notes |
|---|---|---|
| Text generation, graph extraction, calculation planning | Chat model adapter: `ollama` | Default: native Ollama with `vylinh` (3.09B). |
| Dense embeddings | Ollama `/api/embed` | Default: `bge-m3` (1024 dimensions). |
| Lexical retrieval | FastEmbed `Qdrant/bm25` | Complements semantic search for exact codes, identifiers, dates. |
| Reranking (optional) | TEI cross-encoder endpoint | Default: `Alibaba-NLP/gte-multilingual-reranker-base`. Fails open on errors. |
| Document parsing | Dedicated parsers: `pypdf`, `python-docx` | Extracts structured text with source provenance. |
| Optional OCR (scanned PDFs, images, images embedded in PDF/DOCX/XLSX) | `ocr.py`: Tesseract (TSV + confidence) or a VLM via Ollama; `pypdfium2` + Pillow | Active only when `INGESTION_OCR_ENABLED=true` (embedded images additionally require `INGESTION_OCR_EMBEDDED_IMAGES=true`); licenses: pypdfium2 (Apache-2.0/BSD-3-Clause), Pillow (MIT-CMU/HPND), Tesseract (Apache-2.0). |
| Optional ASR transcription (audio, video, video-keyframe OCR) | `transcription.py`: faster-whisper (bundled PyAV) or OpenAI-compatible endpoint `/v1/audio/transcriptions`; `ffmpeg` | Active only when `INGESTION_ASR_ENABLED=true` (video additionally requires `INGESTION_VIDEO_ENABLED=true`, keyframe OCR requires `INGESTION_VIDEO_KEYFRAME_OCR=true`); licenses: faster-whisper (MIT), PyAV (BSD-3-Clause), ffmpeg (LGPL/GPL depending on build). |
| Vector index | Qdrant dense and sparse vectors | Filtered by tenant, knowledge base, and document ID. |
| Knowledge graph | Kuzu behind graph-service | Grounded entities and evidence-backed relations. |

## 2. Accepted knowledge sources

- **Supported:** PDF with extractable text (`.pdf`), Word (`.docx`), Plain text (`.txt`), Markdown (`.md`), HTML (`.html`), Spreadsheets (`.xlsx`, `.csv`) — images (`.png`, `.jpg`, `.jpeg`, `.webp`) when OCR is enabled; audio (`.mp3`, `.wav`, `.m4a`, `.oga`, `.ogg`, `.opus`, `.flac`) and video (`.mp4`, `.mkv`, `.mov`, `.webm`) when ASR is enabled. File size limit is configurable via `app.documents.max-file-size-mb` (default **20 MB per file**).
- **Unsupported:** Encrypted PDFs, legacy binary files (`.doc`, `.xls`), corrupted archives. Scanned and image-only PDFs ingest through the optional OCR stage (§7), off by default.

## 3. Asynchronous ingestion

```mermaid
flowchart LR
    Upload[Store raw file] --> Job[Async ingestion job]
    Job --> Parse[Structural parse]
    Parse --> Chunk[Knowledge units]
    Chunk --> Dense[BGE-M3 encode]
    Chunk --> Sparse[FastEmbed BM25 encode]
    Chunk --> Extract[Graph entity extraction]
    Dense --> Qdrant[(Qdrant)]
    Sparse --> Qdrant
    Extract --> Kuzu[(Kuzu Graph)]
```

- **Statuses:** `PENDING` → `PROCESSING` → `COMPLETED` (or `FAILED`).
- **Idempotency:**
  - Identical SHA-256 within the same knowledge base: returns existing document without reprocessing.
  - Same filename with changed content: updates document in place, resets status to `PENDING`, and replaces vector/graph entities.
- **Resource limits:** `INGESTION_WORKER_CONCURRENCY` (default 4) governs document concurrency. `GRAPH_EXTRACTION_MAX_OUTPUT_TOKENS` (512) caps tokens per graph batch (max 2 entities, 2 relations per unit).
- **Optional OCR:** When `INGESTION_OCR_ENABLED=true`, text-free pages are rasterized and recognized inside the parse step; results are cached per fingerprint (§7). The `COMPLETED` event additionally carries `text_source` and `page_count` when OCR participates.

## 4. Structure and spreadsheet handling

- **Chunking:** Prose blocks target **800 characters with 120-character overlap**. Tables, headings, and code use zero character overlap. Fragmented tables repeat header lines to preserve context.
- **Spreadsheets:**
  - *Semantic representation:* Normalized rows include sheet name, cell range, headers, and values.
  - *Deterministic calculation:* Model plans restricted JSON operations (`count`, `sum`, `average`, `min`, `max`, `sort`, `top`, `bottom`) executed safely via Polars on derived Parquet files.

## 5. Hybrid query processing

```mermaid
flowchart TD
    Query[User query] --> Gate{Clear greeting / nonsense?}
    Gate -->|Yes and not sensitive| Polite[History-aware reply, no citations]
    Gate -->|No / uncertain| Plan[Rewrite follow-up query]
    Plan --> Route[Route: Calc -> Relational -> Exact -> Semantic]
    Route --> Dense[Dense ranking]
    Route --> Sparse[BM25 ranking]
    Route --> Graph[Graph entity traversal]
    Dense --> Fusion[Weighted RRF fusion]
    Sparse --> Fusion
    Graph --> Fusion
    Fusion --> Rerank[TEI reranking - optional]
    Rerank --> Select[Select 5 primary units]
    Select --> Neighbors[Neighbor & table completion]
    Neighbors --> Generate[Grounded generation]
```

**Intent gate:** Hand-written Vietnamese/English rules intercept only high-confidence greetings, social-only messages, and obvious nonsense; these replies skip answer caches, embeddings, planning, retrieval, and LLM calls. Replies reference the recent topic when appropriate and carry no citations. Sensitive questions, codes/identifiers, and substantive follow-ups retain RAG; uncertainty defaults to retrieval. This is not a trained semantic classifier.

1. **Contextual Query Planning:** Follow-up questions are reformulated into standalone search queries based on recent conversation turns.
2. **Routing:** Order: `calculation` → `relational` → `exact` → `semantic` with profile-specific weights.
3. **Retrieval:** Fetches up to 40 dense, 40 sparse, and 20 graph candidates concurrently.
4. **Fusion:** Profile-weighted RRF with $k=30$, retaining top 30 candidates.
5. **Reranking:** Optional cross-encoder scoring.
6. **Selection & Expansion:** Selects 5 primary units (soft limit 2 per document), completed with structural table siblings (`table_id`) and eligible neighbors up to 8 total units.

## 6. Grounding and response behavior

- **Full Enumeration:** Prompt instructions require all listed items, identifiers, and values. Answer generation defaults to `LLM_MAX_OUTPUT_TOKENS=1024`; graph extraction keeps its independent 512-token budget.
- **Structured Citations:** Facts are marked with `[S1]`, `[S2]`. The control plane validates document visibility and ownership before emitting the authoritative final response and source cards.
- **Abstention:** If evidence is insufficient, the system abstains rather than hallucinating.
- **Native Streaming:** Ollama NDJSON or OpenAI-compatible SSE → server-streaming gRPC → client SSE. Cumulative polished snapshots replace previous drafts; an incomplete tail, token, or placeholder is withheld until it can be cleaned safely. Drafts have no links/source cards and are never persisted.
- **Sensitive Questions:** Full generation, citation, and truncation checks precede display; truncated or unauthorized sensitive answers expose no draft.


## 7. Optional OCR — scanned PDFs and images

The OCR stage is **off by default** (`INGESTION_OCR_ENABLED=false`): while disabled, the pipeline behaves exactly like the text-only build and text-free PDFs fail with the legacy "PDF document contains no extractable text; scanned PDFs are not supported" error.

- **Activation:** `INGESTION_OCR_ENABLED=true` on the worker; image uploads (`.png`, `.jpg`, `.jpeg`, `.webp`) additionally require `OCR_UPLOADS_ENABLED=true` on the API (Spring). Licenses: `pypdfium2` (Apache-2.0/BSD-3-Clause), Pillow (MIT-CMU/HPND); the Docker image ships `tesseract-ocr` with the `vie`/`eng` packs.
- **Per-page gate:** A PDF page with fewer than `INGESTION_OCR_MIN_TEXT_CHARS_PER_PAGE` (default 32) visible characters is rasterized at `INGESTION_OCR_DPI` (300) and recognized; text-bearing pages keep the untouched fast path.
- **Embedded document images:** Additionally enable `INGESTION_OCR_EMBEDDED_IMAGES=true` to read **embedded images**: PDF pages that *do* have text (gate-failing pages are already fully rasterized) get their image XObjects recognized individually; `.docx` (`word/media/`) and `.xlsx` (`xl/media/`) media parts are scanned inside the package. Best-effort, no text-layer duplication: images below 32px or undecodable are skipped, at most 64 images per document, results under 8 characters (logos, icons) are dropped; OCR blocks carry the `ocr-v1` source with `ocr_source=embedded-image`, and share the §7 fingerprint cache. **Citation location:** DOCX estimates page numbers from page-break markers in the file (`w:lastRenderedPageBreak`, `w:br[@w:type="page"]`) — best-effort; files without markers count as page 1; OCR blocks are interleaved at the image position with `section_path` from the preceding headings. XLSX assigns `sheet_name` of the anchoring sheet (read from the package relationship chain; left empty when it cannot be resolved). `parser_version` is surfaced end-to-end: a KEYWORD payload index on Qdrant (filterable as `parser_version=ocr-v1`), the retrieval DTO (`RetrievedKnowledgeUnit`), gRPC `Citation`, Spring, and the frontend (OCR badge on the citations panel). The retrieval cache (chunk codec, schema v2) and semantic-answer cache (schema v2) invalidate older entries — schema-v1 payloads are rejected and recomputed normally (fail-open). Bad images are skipped silently, but **3 consecutive provider failures** (missing tesseract, VLM outage, all timeouts) fail the document preserving the original error kind (transient → retry).
- **Bounds:** At most `INGESTION_OCR_MAX_PAGES` (300) pages per document; the per-page megapixel cap (`INGESTION_OCR_MAX_MEGAPIXELS_PER_PAGE=25`) downsizes oversized pages instead of rejecting them; a page timeout (`INGESTION_OCR_TIMEOUT_SECONDS_PER_PAGE=60`) becomes a permanent failure (no retry); recognition runs `INGESTION_OCR_PAGE_CONCURRENCY=2` pages in parallel.
- **Providers:** `INGESTION_OCR_PROVIDER=tesseract` (default; TSV parsing with confidence; `INGESTION_OCR_LANGUAGES=vie+eng`; PSM=3) or `ollama-vlm` (requires `OCR_VLM_MODEL_ID`; calls Ollama's `/api/chat` with base64 images).
- **Result cache:** OCR parses are cached as JSON under `<document>/ocr/<fingerprint>.json`; the fingerprint binds the raw file SHA-256 to the OCR configuration (provider, DPI). A matching fingerprint skips recognition entirely on reindex; a corrupted or mismatched artifact falls back to a full parse; cache write failures are logged and never block ingestion.
- **Metadata:** The `COMPLETED` status event and document API carry `text_source` (`text`/`ocr`/`mixed`) and `page_count`; the frontend shows an OCR badge and previews images inline.

## 8. Optional ASR — audio and video transcription

The ASR stage is **off by default** (`INGESTION_ASR_ENABLED=false`, `INGESTION_VIDEO_ENABLED=false`): while disabled, media uploads are rejected up front at the API or fail with unsupported format errors.

- **Activation:** `INGESTION_ASR_ENABLED=true` on the worker; audio uploads (`.mp3`, `.wav`, `.m4a`, `.oga`, `.ogg`, `.opus`, `.flac`) require `ASR_UPLOADS_ENABLED=true` on the API (Spring); video uploads (`.mp4`, `.mkv`, `.mov`, `.webm`) additionally require `INGESTION_VIDEO_ENABLED=true` on the worker and `VIDEO_UPLOADS_ENABLED=true` on the API.
- **Dual providers:**
  - `faster-whisper` (default, MIT): decodes containers directly through bundled PyAV/FFmpeg, requiring no system ffmpeg binary for standalone audio files.
  - `openai-compat`: posts payloads to a configured `/v1/audio/transcriptions` endpoint (Speaches, whisper.cpp server, etc.); normalizes audio into 16 kHz mono WAV via ffmpeg first.
- **Video ingestion:** Demuxes the audio track via system ffmpeg into 16 kHz mono for ASR. When `INGESTION_VIDEO_KEYFRAME_OCR=true` is enabled (requires the OCR stage §7), ffmpeg samples keyframes (`fps=1/{interval}`) with timestamps from the `showinfo` filter; sampled frames are recognized best-effort, a streak of 3 consecutive provider failures fails the document preserving the error kind; generates `ocr-v1` blocks carrying `ocr_source=video-keyframe` and `text_source=mixed`.
- **Timestamp buckets:** Media positions (seconds) map into page-equivalent buckets (`INGESTION_ASR_TIMESTAMP_BUCKET_SECONDS`, default 60s, 1-based) to seamlessly reuse existing citation machinery without schema changes; segment start/end seconds are preserved in block metadata.
- **Bounds & Caching:** Maximum media duration guard (`INGESTION_ASR_MAX_DURATION_SECONDS`, default 3600s, probed via ffprobe when available) and document transcription timeout (`INGESTION_ASR_TIMEOUT_SECONDS=3600`). Parse results are cached under `<document>/asr/<fingerprint>.json` (schema `asr-artifact-v1`), binding the raw SHA-256, provider tag, and bucket seconds.
- **Metadata & UI:** Status events carry `text_source="asr"` (or `"mixed"` when keyframe OCR is active); the frontend displays an ASR badge and native `<audio>` / `<video>` controls.


## 9. Implementation map

| Concern | Primary source files |
|---|---|
| Upload & lifecycle | `DocumentService.java`, `DocumentFileValidator.java` |
| Parsing & chunking | `extraction.py`, `chunking.py`, `pipeline.py` |
| Optional OCR ingest | `ocr.py`, `ocr_artifacts.py` |
| Optional ASR ingest | `transcription.py`, `extraction.py` |
| Model adapters | `chat.py`, `embedding.py`, `sparse.py` |
| Intent, retrieval & planning | `intent.py`, `query_plan.py`, `retrieval.py`, `reranking.py` |
| Graph projection | `entity_extraction.py`, `search.py` |
| Calculation engine | `calculation.py`, `spreadsheets.py` |
