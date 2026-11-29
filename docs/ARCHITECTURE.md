# OpenVie architecture

[Documentation index](README.md) · [Development](DEVELOPMENT.md) · [Deployment](DEPLOYMENT.md)

This reference describes OpenVie's runtime architecture, trust boundaries, and component responsibilities.

## 1. Runtime topology

```mermaid
flowchart TB
    subgraph Clients[Clients]
        Web[Next.js web console]
    end
    subgraph App[Application services]
        Gateway[Apache APISIX :8088]
        Business[Spring Boot API :8080]
        AI[FastAPI AI & gRPC :50051]
        Worker[Document ingestion worker]
        Lakehouse[DuckDB Lakehouse OLAP engine]
    end
    subgraph Storage[Storage & queues]
        PG[(PostgreSQL)]
        Redis[(Redis)]
        RabbitMQ[(RabbitMQ)]
        Qdrant[(Qdrant)]
        Kuzu[(Kuzu graph)]
        Objects[(SeaweedFS S3 / Parquet Lakehouse)]
    end
    subgraph Models[AI models]
        LLM[Ollama / Vylinh 3B]
        Embed[Ollama / BGE-M3]
        Reranker[TEI cross-encoder]
    end
    Web --> Gateway
    Gateway -->|/api/v1/*| Business
    Gateway -->|/*| Web
    Business --> PG & Redis & Objects
    Business -->|ingestion events| RabbitMQ
    RabbitMQ --> Worker
    Business -->|internal gRPC| AI
    Worker --> Redis & Objects & Qdrant & Kuzu & Embed & LLM
    AI --> Redis & Objects & Qdrant & Kuzu & Embed & LLM
    AI -. optional .-> Reranker
    Lakehouse --> Objects
    RabbitMQ -->|CDC events| Lakehouse
```

Key boundaries:

- **Client to Edge:** Apache APISIX (:8088) reverse-proxies `/api/v1/*` to Spring Boot (:8080) and `/*` to Next.js (:3000) with edge rate limiting (`limit-req`).
- **Internal gRPC:** Spring communicates with Python AI (:50051) using server-streaming `GenerateAnswer`; document-unit reads and index deletion remain unary.
- **Data Isolation:** PostgreSQL is Spring-exclusive. Qdrant, Kuzu, and RabbitMQ ingestion workers are managed by Python. SeaweedFS holds raw uploads and Parquet artifacts.

## 2. Four-plane delivered boundary

| Plane                 | Delivered                                                                                                                                                                 |
| --------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Control**           | Spring Boot workspace/auth/chat API, PostgreSQL persistence (orgs, workspaces, memberships, notification channels), Redis runtime state.                                  |
| **Async data**        | RabbitMQ ingestion, document workers, SeaweedFS storage, Qdrant vectors, Kuzu graph. Optional OCR for scanned PDFs/images (off by default).                               |
| **Inference**         | FastAPI server-streaming answer gRPC, high-confidence greeting/nonsense gate, tenant-scoped hybrid RAG, lexical sensitive query routing, grounded generation with citations. |
| **Offline alignment** | Local trace replay evaluating sensitive routes and citation markers without remote API calls.                                                                             |

## 3. Data ownership

- **PostgreSQL (Spring):** Authoritative state for organizations, workspaces, accounts, permissions, chat sessions, turns, audit logs, and transactional outbox/inbox. The Flowable engine tables (`ACT_*`, `FLW_*`) for the e-Office document approval live in the same PostgreSQL, with schemas managed by the engine — right next to the business tables, no extra container.
- **Qdrant & Kuzu (Python):** Materialized dense/sparse vectors and entity knowledge graphs. No business SQL access.
- **SeaweedFS (S3):** Raw source document storage, derived spreadsheet Parquet tables, and partitioned Snappy-compressed Lakehouse Parquet archives (audit, chat, document, workflow) for analytical workloads.
- **DuckDB (Python):** Embedded OLAP analytical query engine executing SQL aggregations and reporting directly over Lakehouse Parquet partitions without touching or loading the transactional PostgreSQL database.
- **Redis:** Checkpoint leases for workers, rate limiting, and optional caches (off by default).

## 4. Key execution flows

### Chat execution

1. Client submits message with JWT via APISIX gateway.
2. Spring authenticates workspace scope, checks idempotency key, persists user turn as `PENDING`.
3. Spring invokes server-streaming gRPC `GenerateAnswer` with recent history.
4. Python answers high-confidence greetings/nonsense directly, using history without embedding, retrieval, model calls, or citations. Other questions use contextual planning, hybrid retrieval, and native Ollama/OpenAI-compatible token streams; previews are polished before emission.
5. Spring forwards provisional replacement snapshots as SSE `content`; the client does not render draft links or source cards. Sensitive questions emit no previews.
6. Spring validates the knowledge revision and citation permissions, commits the assistant turn as `COMPLETED`, then emits SSE `complete` with the authoritative response JSON and sources.
7. Revision changes emit `reset` before the single bounded regeneration attempt; failures emit `error`, never persist drafts. Cancellation observed before commit marks the turn `FAILED`/`REQUEST_CANCELLED` and cancels gRPC/provider work; disconnects cannot undo an answer already committed before they are observed.

POST `/api/v1/chat/sessions/{sessionId}/messages` retains its request body and JWT authentication but returns `text/event-stream` events: `content`, `reset`, `complete`, `error`. `Cache-Control: no-cache, no-transform` and `X-Accel-Buffering: no` prevent proxy/compression buffering. The UI shows a writing status, subtle dots and cursor, and disables animations for reduced motion.

### Document ingestion

1. Client uploads document (up to 20MB) to Spring API.
2. Spring stores raw object in SeaweedFS, records outbox event, returns HTTP 202 Accepted.
3. Outbox relay forwards message to RabbitMQ. Worker claims job lease via Redis, sets `PROCESSING`.
4. Worker parses text, chunks content, extracts BGE-M3 vectors, indexes Qdrant, projects Kuzu graph entities.
5. Worker publishes `COMPLETED` to RabbitMQ; Spring marks document `COMPLETED`.

### Two-level document approval

1. A workspace member submits a COMPLETED document with a publish target (`workspace`, `shared`, or `public`); Spring starts the embedded Flowable process `eofficeDocumentApproval` in the shared PostgreSQL.
2. The scoring service task applies the shared sensitivity contract (`contracts/approval/v1/sensitive-policy.json`, `sensitive-keyword-v1`) — Java has no second keyword list — and the system (not the submitter) fixes the approval level: sensitive or `shared`/`public` targets need level 2 (`ORG_OWNER`), ordinary documents stay at level 1 (`WORKSPACE_ADMIN`).
3. Authority short-circuit: a workspace publishing an ordinary (`workspace`-target, non-sensitive) document by someone who already holds that workspace's approval authority — its admin, or the org owner (the General case) — is decided by their own authority in the same transaction; the process still runs its APPROVE path (uniform history), audited with `selfApproved=true`. No ceremony is added where the submitter already holds the reviewing authority; sensitive documents always keep the review.
4. Self-approval guard: inside a real review the submitter may withdraw (reject with a reason) or hand the task upward, but a decision on an own document requires another reviewer — only the org owner, the terminal authority of the chain, decides an own submission (`selfDecision` audited). A claimed task is completed only by its claimant; an unclaimed task of the approval group is claim-on-complete.
5. Every transition is audited (`workflow_process`): start, claim (one claim per task; the group queue keeps seeing it), approve, reject (reason is mandatory), and the explicit L1→L2 hand-off — level skipping is not offered. `GET /api/v1/workflow/processes/{id}/log` returns the workspace-scoped audit trail of one process with actor display names resolved server-side; the approvals page shows it as a per-process log dialog.
6. SLA timers are per-organization configurable (`workflow_sla_configs`, defaults `openvie.workflow.*` = PT24H reminder / PT48H escalation): the reminder never interrupts the task, escalation interrupts it and moves an overdue level 1 task to the owner queue, both audited (`overdue`, not a manual decision).
7. Runtime state lives in the engine's `ACT_*` tables, so an API restart (deploy or crash) rediscovers the running process and pending task without replay; workflows are claimed and completed by live membership, so a foreign-workspace task or process is answered with an explicit 403.
8. Authoritative decision write-back: upon terminal settlement (approved or rejected), `DocumentApi.recordApprovalDecision` commits `approval_status`, timestamp, and the deciding user directly onto the `documents` record, invalidating document caches and publishing `WorkflowDecisionEvent` for transactional submitter email notification (`WORKFLOW_DECIDED`).

#### D. BizApp runtime (Tier 3 — installable apps)

1. An `ORG_OWNER` installs a marketplace template (`platform:crm` or a company-crafted copy): the manifest validator gates first, the manifest freezes onto `bizapp_installations`, and the engine deploys the `bizapp-<kind>` BPMN when the app declares an approval block.
2. Users work through manifest-generated form/registry/timeline/report views; every record lands in the shared JSONB table `bizapp_records`, strictly validated against the schema with workspace RBAC re-resolved per request — the client is never trusted.
3. Submitting for approval starts a Flowable process completed through the generic engine inbox; the terminal delegate writes the decision into `runtime` and raises the `bizapp.<kind>.record.decided` webhook after commit.
4. Outbound HTTP pulls secrets from the AES-256-GCM credential vault (`BIZAPP_ENC_KEY`); every step is audited and pushed through the HMAC-signed webhook outbox. Details: [BIZAPPS.md](BIZAPPS.md).

#### E. Three-Tier Conversational Architecture & Graph Toggle (v1.0.0)

The platform strictly isolates application management from document knowledge retrieval:
1. **Tier A (Deterministic):** Catalog listings, app details, and server-authoritative action execution. Zero LLM calls, zero knowledge base writes.
2. **Tier B (Structured LLM):** Intent routing and manifest drafting via isolated `CompleteJson` RPC with strict schema contracts.
3. **Tier C (Document RAG):** Multi-channel hybrid retrieval governed by `GRAPH_RETRIEVAL_ENABLED` toggle (defaults to `true`). When disabled, graph HTTP queries are skipped entirely. All normal turns enforce `excluded_document_kinds` against system records.

Published module boundaries `BizAppRuntimeApi` and `ChatRuntimeApi` enforce strict acyclic dependency graphs across the monolith.

## 5. Security and isolation

- **Three-tier RBAC:** `ORG_OWNER` (organization administration), `WORKSPACE_ADMIN` (workspace-level moderation), `MEMBER` (workspace interaction and self-upload management).
- **Tenant Isolation:** Qdrant and Kuzu filter queries by `tenant_id` (representing the workspace).
- **Transport Security:** Plaintext gRPC in development; TLS mTLS certificate authentication required in production (`AI_GRPC_PLAINTEXT=false`).
- **Machine-to-Machine API Keys:** Token format `ovk_...` authenticates as an active service-member user row with live membership checks, enforcing identical RBAC and tenancy guarantees without separate code paths.
- **Distributed Rate Limiting:** `ConsumerRateLimitFilter` meters authenticated requests per `tenant:user` in Redis, failing open during Redis outages to maintain service availability.
- **Cryptographic Webhooks:** Outbound events are signed with HMAC-SHA256 (`X-OpenVie-Signature: t=...,v1=...`) via a transactional outbox with bounded exponential retries.
