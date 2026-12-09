<p align="center">
  <img src="docs/assets/openvie-logo.svg" width="260" alt="OpenVie">
</p>

<p align="center">
  <sub>An open-source framework for building and extending internal business apps on a headless core.</sub>
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache%202.0-blue.svg" alt="Apache 2.0"></a>
  <a href="https://discord.gg/zbQbA8GqW"><img src="https://img.shields.io/badge/Discord-join-5865F2?logo=discord&amp;logoColor=white" alt="Discord"></a>
</p>

<p align="center">
  <a href="#framework-not-a-single-app">Framework</a> ·
  <a href="#dx-os">DX-OS</a> ·
  <a href="#features">Features</a> ·
  <a href="#technology-stack">Technology stack</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#project-structure">Project structure</a> ·
  <a href="#getting-started">Getting started</a> ·
  <a href="#bizapps">BizApps</a> ·
  <a href="#api">API</a> ·
  <a href="#documentation">Documentation</a>
</p>

OpenVie is an open-source framework for building, running, and extending internal business applications. It combines a headless core — identity, API gateway, data, workflow, events, audit, analytics — with **BizApps**, a declarative layer that turns a JSON manifest into a working app, and a built-in knowledge/AI layer.

RAG is part of the core and serves two jobs: document Q&A over enterprise knowledge bases, and context for in-app assistants in BizApp. It indexes documents and app records, answers with citations, and helps AI draft manifests.

Instead of adding a new backend for every business process, teams define forms, records, reports, approval flows, and integrations in a BizApp and install it on the same platform. The core stays stable; apps change with the business.

## Framework, not a single app

OpenVie is a framework first. The core is stable and versioned; applications, connectors, and integrations plug in through published contracts. A BizApp is an example of what the framework can run, not the product itself.

| Extension surface | Contract | What you can build |
| --- | --- | --- |
| **Declarative applications** | `bizapp.v1` JSON manifest | Forms, registries, timelines, reports, approvals, and hooks without a new backend |
| **HTTP API** | `/api/v1/**` OpenAPI | External clients, bots, scripts, and custom UIs |
| **Internal AI and gRPC** | `proto/` and `contracts/ai` | New AI capabilities, model routing, and retrieval extensions |
| **Event integration** | HMAC-signed webhooks | Reactions to document, workflow, and BizApp events |
| **Connectors and blocks** | BizApp blocks for email, webhook, HTTP, and MQTT | Inbound and outbound integrations — including MQTT OT/IoT telemetry reads — with the credential vault, allowlists, SSRF protection, retries, and dedupe |
| **Edge and identity** | APISIX routes and Keycloak realms | Self-hosted deployment, SSO, rate limits, and WAF rules |
| **Templates** | Marketplace and `openvie.template.v1` | Export, import, remix, and publish app templates |

### Extend, don't fork

- App-level changes are declarative: install or upgrade a `bizapp.v1` manifest.
- Integration-level changes use published contracts: REST, gRPC, webhooks, and connectors.
- Core-level changes stay in the open-source repository under Apache-2.0.
- The same core serves every workspace; there is no per-app backend, migration, or deployment.

## DX-OS

OpenVie is an open-source implementation of the **DX-OS** (digital enterprise operating system) model and an extensible framework for assembling business capabilities on a shared headless core. DX-OS is not a computer operating system; it is a headless enterprise architecture that keeps one stable core and assembles business capabilities on top of it. The core stays the same while teams add forms, records, reports, approvals, and integrations as declarative BizApps.

### Three-tier architecture

| Tier | DX-OS role | In OpenVie | Boundary |
| --- | --- | --- | --- |
| **Tier 1 — Headless service core** | Shared identity, API, data, workflow, events, audit, analytics, and AI for every workspace | `api/` (Spring Boot, Java 21), `rag-chatbot-fastapi/` (FastAPI, gRPC, workers, DuckDB Lakehouse), `apisix/` (edge gateway), `docker-compose.yml` (PostgreSQL, Redis, RabbitMQ, Qdrant, Kuzu, SeaweedFS) | No end-user business UI; JSON over `/api/v1/**` plus internal gRPC only; the gateway never replaces in-API authorization |
| **Tier 2 — H-P-D-I capability space** | Where a workspace assembles the interface and operates installed apps | `frontend/` (Next.js console, admin, BizApp runtime and composer) | Data is reached only through APISIX and `/api/v1/**`, which re-check membership and RBAC on every request |
| **Tier 3 — Digital business platform** | Selectable business capabilities without rebuilding the core | BizApp `bizapp.v1` manifests, marketplace templates, visual composer, AI drafting, approval, email, webhook, and HTTP/MQTT external-call blocks, and declarative reports; v1.2.3 | A new process, form, or report is configuration, not a new service, migration, or API |

Tier 1 delivers the mandatory core services: identity and SSO, API gateway, structured data, unstructured data and Lakehouse, and workflow. The BizApp platform is the Tier-3 business capability layer built on those services.

### H-P-D-I in the running system

| Control space | Question | OpenVie |
| --- | --- | --- |
| **H — Human** | Who is responsible, what may I do, and what is waiting for me? | Three-role RBAC (`ORG_OWNER`, `WORKSPACE_ADMIN`, `MEMBER`), task inbox, approval steps, and the audited actor on every change |
| **P — Process** | Which step is this record in, and what are its conditions? | Flowable BPMN 2.0 approvals with SLA reminders/escalation, the generic workflow engine, and BizApp hooks and reports |
| **D — Data** | Where does this evidence come from, and when was it updated? | PostgreSQL/Flyway, SeaweedFS S3, Qdrant/Kuzu, partitioned Parquet/DuckDB Lakehouse, provenance hashes, lineage, and immutable audit |
| **I — Intelligence** | Is there a suggestion with sources, inside my permissions? | Workspace-scoped document Q&A with citations, app-record assistants, and AI manifest drafting; the assistant advises, people decide |

### Design principles

| Principle | OpenVie |
| --- | --- |
| **(i) Lifecycle and velocity separation** | Transactional PostgreSQL stays separate from the Parquet Lakehouse queried by embedded DuckDB; RabbitMQ CDC streams analytical events without loading the core database |
| **(ii) IT and OT convergence** | Supported at the integration layer: BizApp `external_call` jobs read MQTT topics (QoS 0/1, bounded read, schedule or record-triggered) and land OT/IoT telemetry as deduplicated records under the same RBAC, reports, approvals, and audit trail as IT data. Not a full industrial stack: there is no native OPC-UA, Modbus, SCADA/DCS, historian, or real-time control loop |
| **(iii) Next-generation data governance** | Document provenance, data-lineage DAG, data-quality assertions, SHA-256 evidence hashes, immutable audit logging, and transactional outbox/inbox queues |
| **(iv) Zero-trust and GitOps** | Keycloak OIDC, APISIX rate limits and WAF rules, rotating JWTs, scoped `ovk_` API keys, internal mTLS gRPC, ClamAV scanning, and GitOps/self-recovery scripts |

### DTI and H-P-D-I

**DTI** measures the digital assets a business already has; **H-P-D-I** measures where control actually sits. They are not the same ladder, and a high DTI does not prove that manual work has been released. OpenVie does not derive a DTI score or an H-P-D-I ratio from the number of apps, screens, or manifests.

The DX-OS reference seven-layer stack maps to the [technology stack](#technology-stack) below, and per-capability status is tracked in the [documentation index](docs/README.md).

## Features

- **One shared headless core** — identity, API, data, workflow, events, audit, and analytics for every app; no backend rebuild per app.
- **BizApps** — install business apps as `bizapp.v1` manifests; forms, registries, timelines, reports, and approval flows are generated from configuration, with no separate backend.
- **Document Q&A for teams** — workspace-scoped knowledge bases; ingest PDF, DOCX, spreadsheets, Markdown, and HTML; answers include citations; document permissions are checked before answering.
- **RAG for app data** — BizApp records and digests are indexed; the in-app assistant answers over that data.
- **Composer and AI drafting** — build on a canvas, edit JSON, or let AI draft a manifest from chat history.
- **Workflow and approvals** — one- or two-level Flowable BPMN, SLA reminders/escalation, shared task inbox.
- **Integration** — email, HMAC-signed webhooks, and HTTP/MQTT connectors; MQTT reads bring OT/IoT telemetry into records, with credential vault, allowlists, SSRF protection, retries, and dedupe.
- **Data and analytics** — PostgreSQL, SeaweedFS, Qdrant/Kuzu, Parquet, and DuckDB; transactional data stays separate from analytics.
- **Self-hosted** — Docker Compose, Apache APISIX, Keycloak, and local Ollama.

## Technology stack

| Layer | Stack |
| --- | --- |
| **Business API** | Java 21, Spring Boot 4.0.6, Flowable BPMN 2.0, Flyway, Maven |
| **AI service** | Python 3.11–3.12, FastAPI 0.136, Uvicorn, gRPC, Pydantic |
| **Web console** | Next.js 16.2, React 19.2, TypeScript, Tailwind CSS 4, TanStack Query, React Flow, TipTap |
| **Primary data** | PostgreSQL 16, Redis 7.2, RabbitMQ 3, SeaweedFS 3.85 |
| **Retrieval** | Qdrant 1.19, Kuzu 0.11, FastEmbed BM25, DuckDB |
| **Identity and edge** | Keycloak 26.3, Apache APISIX 3.19, HMAC webhooks, JWT/API keys |
| **Models** | Ollama `vylinh` (chat) and `bge-m3` (embeddings); optional TEI reranker, local OCR and ASR |

## Architecture

```mermaid
flowchart TB
    Apps["BizApps: CRM · Booking · Signature · Custom"] --> APISIX["Apache APISIX"]
    Web["Next.js console"] --> APISIX
    APISIX --> API["Spring Boot API"]
    API --> Runtime["BizApp runtime"]
    API --> IAM["Keycloak · RBAC"]
    API --> Data[("PostgreSQL · SeaweedFS · Qdrant · Kuzu")]
    API --> WF["Flowable BPMN"]
    API --> Events["RabbitMQ · webhooks"]
    API --> AI["AI · RAG"]
    API --> Lakehouse["DuckDB Lakehouse"]
```

Spring Boot owns the business API, authorization, and PostgreSQL state. Python FastAPI handles inference, document ingestion, and retrieval indexes. Next.js provides the web client, APISIX is the edge gateway, and Keycloak issues OIDC identities.

## Project structure

```text
OpenVie/
├── api/                          Spring Boot business core
│   ├── src/main/java/com/openvie/api/   auth, tenant, chat, document, bizapp, workflow, integration
│   └── src/main/resources/       configuration, Flyway migrations, marketplace templates
├── rag-chatbot-fastapi/          FastAPI AI service
│   └── app/                      modules, ingestion workers, graph service, generated gRPC contracts
├── frontend/                     Next.js web console and BizApp runtime UI
│   ├── src/app/                  localized console, admin, and auth routes
│   ├── src/components/           UI, chat, and BizApp composer
│   └── messages/                 en/vi message catalogs
├── contracts/                    bizapp.v1, approval, ingestion, AI schemas, fixtures, Postman
├── proto/                        gRPC contract for GenerateAnswer
├── apisix/                       edge gateway routes and configuration
├── keycloak/                     realm import
├── monitoring/                   Prometheus, Alertmanager, and Grafana configuration
├── scripts/                      license, marketplace, AI evaluation, and ops tooling
├── spikes/                       standalone PoCs (e-Office BPMN approval)
├── docs/                         architecture, development, deployment, and feature references
├── docker-compose.yml            local infrastructure stack
├── docker-compose.prod.yml       full production stack
└── README.md
```

Generated dependencies and build output (`node_modules/`, `target/`, `.venv/`) are intentionally omitted.

## Getting started

### Requirements

| Tool | Version | Needed for |
| --- | --- | --- |
| **OS / shell** | Linux, macOS, or Windows 10/11 with WSL2 | All workflows |
| **Git** | Recent version | Clone and contribute |
| **Docker** | Docker Engine + Compose v2 (Docker Desktop on Windows/macOS) | Infrastructure and production stack |
| **JDK** | 21 | Spring Boot API |
| **Python** | 3.11 or 3.12 | AI service |
| **Node.js** | 22 LTS with npm | Web console |
| **GNU Make** | Recent version | Repository task targets |
| **Ollama** | Current release | Local chat and embedding models |

### 1. Clone the repository

```bash
git clone https://github.com/OpenVie/OpenVie.git
cd OpenVie
```

### 2. Configure environment

For local development, copy the templates without overwriting existing files:

```bash
test -f .env || cp .env.example .env
test -f api/.env || cp api/.env.example api/.env
test -f rag-chatbot-fastapi/.env || cp rag-chatbot-fastapi/.env.example rag-chatbot-fastapi/.env
test -f frontend/.env.local || cp frontend/.env.example frontend/.env.local
```

For a production deployment, start from `.env.production.example` instead. The most important variables are:

| Variable | Purpose |
| --- | --- |
| `POSTGRES_PASSWORD` | PostgreSQL password; keep it URL-safe. |
| `TOKEN_KEY` | Access-token signing key; at least 32 random bytes. |
| `BIZAPP_ENC_KEY` | AES key for the BizApp credential vault; generate with `openssl rand -base64 32`. |
| `KEYCLOAK_ADMIN_PASSWORD`, `KEYCLOAK_DB_PASSWORD` | Keycloak administrator and database credentials. |
| `LLM_MODEL_ID`, `TEXT_EMBEDDING_MODEL_ID` | Ollama models; defaults are `vylinh` and `bge-m3`. |
| `CORS_ORIGINS`, `NEXT_PUBLIC_API_BASE_URL` | Public web origin and API base URL in production. |

The full production checklist is in [deployment](docs/DEPLOYMENT.md).

### 3. Run the production stack with Docker Compose

```bash
cp .env.production.example .env.production
# fill in secrets, public URLs, and model settings in .env.production
docker compose -f docker-compose.prod.yml --env-file .env.production up -d --build
docker compose -f docker-compose.prod.yml --env-file .env.production ps
```

Open `http://localhost:8088/setup` to create the owner account and the first workspace. Then open **Marketplace** (`/admin/apps`) to install a template, or **Compose** (`/admin/apps/compose`) to build your first BizApp.

Install Ollama on the host and pull the models described in the local-development section below; the containers reach the host at `host.docker.internal:11434`.

### 4. Run locally for development

#### Install dependencies

```bash
make -C api deps
make -C rag-chatbot-fastapi setup PYTHON=python3.11
npm --prefix frontend ci
```

#### Start the infrastructure

```bash
make -C rag-chatbot-fastapi dev-infra
```

This starts PostgreSQL (`:15432`), Redis (`:16379`), RabbitMQ (`:15673`, management `:25672`), Qdrant (`:16333`), Kuzu Graph (`:8010`), and SeaweedFS (`:18333`/`:18888`). To also run Keycloak and APISIX for SSO and gateway verification:

```bash
docker compose up -d keycloak-db keycloak apisix
```

#### Install Ollama and the models

Install Ollama natively on the host, then run:

```bash
ollama pull bge-m3
ollama pull hf.co/QuantFactory/Arcee-VyLinh-GGUF:Q4_K_M
ollama cp hf.co/QuantFactory/Arcee-VyLinh-GGUF:Q4_K_M vylinh
ollama rm hf.co/QuantFactory/Arcee-VyLinh-GGUF:Q4_K_M
```

For better throughput, set `OLLAMA_NUM_PARALLEL=4` and `OLLAMA_MAX_LOADED_MODELS=3` in the Ollama service environment before restarting it.

#### Apply migrations and start the applications

```bash
make -C api migrate
```

Run each application in its own terminal:

```bash
# Terminal 1: Spring Boot business API (:8080)
make -C api dev

# Terminal 2: Python AI service (:18000, gRPC :50051)
make -C rag-chatbot-fastapi dev PYTHON=python3.11

# Terminal 3: Next.js frontend (:3000)
npm --prefix frontend run dev
```

Open `http://localhost:3000`. The organization-owner admin surface lives under `/admin/organization` on the same dev server.

### 5. Ports and endpoints

| Service | URL or port |
| --- | --- |
| Web console | `http://localhost:3000` |
| Spring Boot API | `http://localhost:8080/api/v1` |
| API documentation (dev only) | [http://localhost:8080/swagger-ui/index.html](http://localhost:8080/swagger-ui/index.html) |
| Python AI service | `http://localhost:18000` · gRPC `:50051` |
| Edge gateway (APISIX) | `http://localhost:8088` |
| Keycloak | `http://localhost:18080` |
| PostgreSQL | `localhost:15432` |
| Redis | `localhost:16379` |
| RabbitMQ / management | `localhost:15673` · `localhost:25672` |
| Qdrant | `localhost:16333` |
| Kuzu graph service | `localhost:8010` |
| SeaweedFS S3 / Filer | `localhost:18333` · `localhost:18888` |

## BizApps

A **BizApp** is a JSON manifest using the `bizapp.v1` contract. The manifest declares entities and fields, views, RBAC, hooks, and executable blocks. On install, OpenVie validates the manifest, freezes the version, generates the UI, and deploys BPMN when the app has an approval step. Records live in a shared JSONB table, validated against the schema with authorization re-resolved on every request.

1. **Author** — use the visual composer or ask AI to draft a manifest from chat.
2. **Validate** — the validator reports errors by path in the manifest.
3. **Install** — freeze the manifest, deploy workflows, and open the app at `/apps/{kind}`.
4. **Run** — users create records, submit for approval, and view reports; hooks send email, webhooks, or call connectors.

Apps use their own RBAC, declarative reports (groupBy, metrics, filters, orderBy; CSV/XLSX export), and an in-app AI assistant; apps with an approval step also keep approval history. Templates can be exported, imported, and remixed.

Adding a new process, form, or report requires no new service, migration, or API. The core stays the same; the BizApp is just declarative data and configuration.

![OpenVie BizApp composer showing entity nodes, an MQTT external call, a report, and a valid manifest](docs/assets/composer.png)

**Visual composer** — build entities and blocks on the canvas, configure a report, and validate the manifest before install.

## Document Q&A and app data

RAG in OpenVie has two surfaces:

- **Enterprise document Q&A** — users upload PDF, DOCX, text, Markdown, HTML, CSV/XLSX files into a workspace knowledge base, ask questions, and get answers with citations. OCR for scanned PDFs/images and ASR for audio/video are optional. Retrieval combines dense, sparse, and graph signals with optional reranking; document permissions are checked before answering.
- **App data** — BizApp records and digests are projected into the knowledge base when an entity enables `knowledge.project`; the in-app assistant answers over that data. AI also drafts and repairs manifests when creating a new app.

The BizApp core (forms, records, reports, approvals, connectors) runs independently of AI. In the standard installation, the AI/RAG layer is enabled by default; individual features can be disabled when only CRUD is needed.

See [ingestion and retrieval](docs/RETRIEVAL.md) for the pipeline, supported formats, and limits.

![OpenVie document Q&A: upload a PDF, ask a question, and inspect the cited page](docs/assets/document-qa.gif)

**Document Q&A** — upload a source, ask a question, and open the cited page.

![OpenVie assistant answers a question about an app record and links the cited BizApp sources](docs/assets/app-data-assistant.png)

**App-data assistant** — ask about a BizApp record and inspect the cited sources.

## Example apps

| BizApp | Business use | Main components |
| --- | --- | --- |
| CRM Lite | Lead and sales pipeline management | registry, form, report, email notification |
| Booking | Appointment intake, approval, and reminders | form, approval, email, webhook, report |
| Signature request | Internal review and hand-off to a signing provider | approval, HTTP connector |

## API

All business capabilities are available over JSON at `/api/v1/**`; the AI tier also exposes internal gRPC. Human clients use a Bearer JWT; machine clients use an `ovk_…` API key as `Authorization: Bearer`. Workspace and role are derived server-side on every request, so there is no tenant header.

| Area | Base path | Covers |
| --- | --- | --- |
| Authentication and setup | `/api/v1/auth`, `/api/v1/setup` | Password login, refresh, SSO exchange, first-run owner |
| Documents | `/api/v1/documents` | Upload, download, metadata, approval state |
| Chat | `/api/v1/chat` | Sessions, messages, SSE and synchronous JSON answers |
| BizApps | `/api/v1/bizapps` | Drafts, install/upgrade, records, reports, credentials |
| Workflow | `/api/v1/workflow` | Document approvals, SLA, task inbox, generic BPMN engine |
| Notifications | `/api/v1/notifications` | Inbox, unread count, read state |
| Administration | `/api/v1/admin/*` | Users, workspaces, API keys, webhook endpoints |
| Analytics | `/api/v1/analytics/lakehouse` | DuckDB OLAP queries over Lakehouse Parquet |

Interactive OpenAPI documentation is enabled in development at `/swagger-ui/index.html`; production disables it. Integration examples, signed webhooks, and the ready-to-import [Postman collection](contracts/postman/openvie_integration.postman_collection.json) live in [integration](docs/INTEGRATION.md).

## Documentation

- [BizApps](docs/BIZAPPS.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Integration](docs/INTEGRATION.md)
- [Document approval](docs/WORKFLOW.md)
- [Keycloak OIDC](docs/KEYCLOAK.md)
- [Deployment](docs/DEPLOYMENT.md)
- [Local development](docs/DEVELOPMENT.md)
- [Ingestion and retrieval](docs/RETRIEVAL.md)
- [Java module guide](api/GUIDE.md) and [Python module guide](rag-chatbot-fastapi/GUIDE.md)
- [Documentation index](docs/README.md)

## Contributing

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) for the license-header, dependency, and pull-request rules, and open an issue before changing public contracts, storage ownership, tenant isolation, or model-data handling. Report vulnerabilities privately through the process in [SECURITY.md](SECURITY.md).

- **Discord:** [discord.gg/zbQbA8GqW](https://discord.gg/zbQbA8GqW)
- **Issues and feature requests:** [GitHub Issues](https://github.com/OpenVie/OpenVie/issues)

## License

OpenVie source is licensed under the [Apache License 2.0](LICENSE), copyright 2026 LinkedNodeDigital. See [NOTICE](NOTICE) and [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).

Third-party packages, container images, model weights, and datasets retain their own terms.

## Maintainers

- **Project:** [github.com/OpenVie/OpenVie](https://github.com/OpenVie/OpenVie)
- **Maintainer:** OpenVie project / LinkedNodeDigital
- **Community and support:** [Discord](https://discord.gg/zbQbA8GqW) · [GitHub Issues](https://github.com/OpenVie/OpenVie/issues)
