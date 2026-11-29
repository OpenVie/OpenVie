# Self-hosted installation

[Documentation index](README.md) · [Development](DEVELOPMENT.md) · [Architecture](ARCHITECTURE.md)

This guide covers deploying OpenVie on an operator-controlled production server.

## 1. Scope and boundaries

- **Included:**
  - `docker-compose.prod.yml`: Full containerized production stack (Postgres, Redis, RabbitMQ, Qdrant, SeaweedFS, Kuzu Graph, Spring Boot API, Python AI Service, Next.js frontend, and Apache APISIX Gateway).
  - `docker-compose.yml`: Data infrastructure only (used for development or hybrid host execution).
  - Template `.env.production.example` and production gateway routes `apisix/routes.prod.yaml`.
- **Operator-owned:** TLS termination (HTTPS), public DNS, external WAF, upload antivirus scanning, backup/restore schedules, and host systemd supervision.
## 2. Prerequisites

- Linux host (Ubuntu 22.04+ recommended) or macOS. On **Windows 10/11**: use Docker Desktop
  with the WSL2 backend and run every compose/make/openssl command from the Ubuntu WSL2
  terminal; large-scale deployments should run on a native Linux box (Docker Desktop caps I/O
  and resources for heavy workloads).
- Docker with Compose plugin, JDK 21, Python 3.11/3.12, Node.js 22 LTS, Make, OpenSSL. On
  Windows, the CLI tooling (Make, OpenSSL) lives **inside the WSL2 distro** — PowerShell does
  not provide it.
- Sufficient disk space for model weights (`vylinh`, `bge-m3`) and vector indexes.

## 3. Configuration preparation

Copy and restrict the production configuration template:
```bash
cp .env.production.example .env.production
chmod 600 .env.production
```
*(On Windows, run this step from the Ubuntu WSL2 terminal — PowerShell has no built-in
`openssl` or `chmod`.)*
Generate unique 32-byte cryptographic secrets via `openssl rand -hex 32` for:
`TOKEN_KEY`, `NOTIFICATION_ENC_KEY` (base64: `openssl rand -base64 32`), `GRAPH_INTERNAL_TOKEN`, `POSTGRES_PASSWORD`, `RABBITMQ_DEFAULT_PASS`, `KEYCLOAK_ADMIN_PASSWORD`, `KEYCLOAK_DB_PASSWORD`.

*Keycloak & SSO production secrets:*
- `KEYCLOAK_ADMIN_PASSWORD`: Strong password for the Keycloak admin console (≥16 random bytes).
- `KEYCLOAK_DB_PASSWORD`: Dedicated PostgreSQL database password for Keycloak.
- `SSO_BACKEND_CLIENT_SECRET`: Reserved for future client-credentials on `openvie-backend` (service accounts are disabled in the realm export). The SSO flow uses public clients + PKCE, so it can stay empty; if you enable that flow later, read the secret from the Keycloak Admin Console and never commit it.
- `SSO_FRONTEND_CLIENT_ID` and `SSO_ADMIN_CLIENT_ID`: Public client ids for the main app and admin surface (defaults `openvie-frontend` / `openvie-admin`).
- `KEYCLOAK_PUBLIC_URL` & `SSO_ISSUER_URI`: Public HTTPS realm URLs (e.g. `https://auth.example.com` or `https://app.example.com/realms/openvie`).
- **TLS & Reverse Proxy Architecture for Keycloak:** Keycloak binds to host-local loopback `127.0.0.1:${KEYCLOAK_PORT:-18080}:8080` (or through the APISIX edge gateway routes `/realms/*`, `/resources/*`, `/js/*`). Never expose Keycloak's HTTP port directly to the public internet; TLS termination (HTTPS) must be handled by an operator-controlled reverse proxy (APISIX, Cloudflare, Nginx, or Caddy). The reverse proxy must forward `X-Forwarded-For`, `X-Forwarded-Proto`, `X-Forwarded-Host`, and `X-Forwarded-Port` (`KC_PROXY_HEADERS: xforwarded` is enabled). Before initial production import, edit `keycloak/realm/openvie-realm.json` to replace the `https://example.com*` placeholder in redirect URIs and web origins of `openvie-frontend` and `openvie-admin` with your actual production domain.

Ensure `CORS_ORIGINS`, `INVITATION_LINK`, and `NEXT_PUBLIC_*` match your public domain. Answer generation uses `LLM_MAX_OUTPUT_TOKENS=1024`; graph extraction retains its independent `GRAPH_EXTRACTION_MAX_OUTPUT_TOKENS=512`. OCR and ASR/video are off by default (text-layer ingestion is unaffected). Enable them via the `INGESTION_OCR_*` and `INGESTION_ASR_*` / `INGESTION_VIDEO_*` blocks in `.env.production` — the variables are forwarded into the `ai-api` container (the image ships tesseract with `vie`/`eng` packs and ffmpeg) and upload gates ride along in `OCR_UPLOADS_ENABLED`, `ASR_UPLOADS_ENABLED`, `VIDEO_UPLOADS_ENABLED`, and `DOCUMENT_MAX_SIZE_MB` on the `api` container; capacity guidance lives in `docs/RETRIEVAL.md` §7 and §8.

Deploy Spring and Python with the same proto version: `GenerateAnswer` is now server-streaming, with no unary compatibility path. Proxies must preserve `text/event-stream`, `Cache-Control: no-cache, no-transform`, and `X-Accel-Buffering: no` without buffering/compressing chat streams. The Next.js same-origin rewrite has been smoke-verified with these headers.

Validate compose structure:
```bash
# Validate production full-stack compose:
docker compose -f docker-compose.prod.yml --env-file .env.production config --quiet
```

## 4. Full-stack containerized deployment (Recommended)

Deploy the complete application and data infrastructure with a single Docker Compose command:

```bash
docker compose -f docker-compose.prod.yml --env-file .env.production up -d --build
```

This containerizes and orchestrates:
1. Data services: Postgres 16, Redis 7, RabbitMQ, Qdrant, SeaweedFS, Kuzu Graph.
2. AI & Ingestion: Python FastAPI + gRPC (:50051) + embedded document worker.
3. Business API: Spring Boot (:8080) with automatic Flyway database migrations.
4. Frontend: Next.js production server (:3000) plus the `frontend-admin`
   surface (`/admin/*`, OIDC client `openvie-admin`).
5. Edge Gateway: Apache APISIX (:8088 or configured `APISIX_PORT`).

Install native Ollama on the host for GPU/Metal hardware acceleration **before**
pulling weights:
- **Linux:** `curl -fsSL https://ollama.com/install.sh | sh`, run as a systemd service.
- **macOS:** download from `https://ollama.com/download` (or `brew install --cask ollama`), run as a LaunchAgent via launchd.
- **Windows:** download the installer from `https://ollama.com/download` (or `winget install Ollama.Ollama`).
Verify with `ollama --version` and `http://127.0.0.1:11434`.
Configure parallelism in the OS service manager:
- **Linux (systemd):** drop-in via `systemctl edit ollama`:
  ```ini
  Environment="OLLAMA_NUM_PARALLEL=4"
  Environment="OLLAMA_MAX_LOADED_MODELS=3"
  ```
- **macOS (launchd):** `launchctl setenv OLLAMA_NUM_PARALLEL 4` and
  `launchctl setenv OLLAMA_MAX_LOADED_MODELS 3`, then restart Ollama.
- **Windows:** system-wide variables, then relaunch Ollama (quit the system-tray icon first):
  ```powershell
  setx OLLAMA_NUM_PARALLEL 4
  setx OLLAMA_MAX_LOADED_MODELS 3
  ```
Download and pin model checkpoints in memory:
```bash
ollama pull bge-m3
ollama pull hf.co/QuantFactory/Arcee-VyLinh-GGUF:Q4_K_M
ollama cp hf.co/QuantFactory/Arcee-VyLinh-GGUF:Q4_K_M vylinh
curl -s -o /dev/null http://127.0.0.1:11434/api/generate -d '{"model":"vylinh","keep_alive":-1}'
curl -s -o /dev/null http://127.0.0.1:11434/api/embed -d '{"model":"bge-m3","input":["warmup"],"keep_alive":-1}'
```

*Optional TEI Reranker container (runs on any OS with Docker; first run pulls the
CPU image and the ~1 GB `Alibaba-NLP/gte-multilingual-reranker-base` checkpoint):*
```bash
docker compose -f docker-compose.prod.yml --env-file .env.production --profile reranker up -d reranker-service
```

## 5. Hybrid deployment mode (Applications on Host)

If running applications directly on the host under systemd rather than containers *(this mode
needs a POSIX shell with a systemd-equivalent supervisor — on Windows run it inside WSL2)*:
```bash
# 1. Start data infrastructure only:
docker compose --env-file .env.production up -d --wait

# 2. Export environment and run services on host:
set -a; . ./.env.production; set +a
make -C rag-chatbot-fastapi setup PYTHON=python3.11 && make -C rag-chatbot-fastapi run PYTHON=python3.11
make -C api migrate ENV_FILE=../.env.production && make -C api run-prod ENV_FILE=../.env.production
npm --prefix frontend ci && npm --prefix frontend run build && npm --prefix frontend run start
```

## 6. First-run setup and owner recovery

1. Navigate to your domain or port 8088. Unclaimed systems route to `/setup`.
2. Register the initial `ORG_OWNER` account and primary workspace. Once created, `/setup` returns HTTP 404 permanently.
3. Offline owner password reset:
```bash
make -C api recover-owner ENV_FILE=../.env.production RECOVER_ARGS="--recover-owner-email=owner@example.com --recover-owner-password=YourNewPassword123"
```

## 7. Verification health checks

```bash
docker compose --env-file .env.production ps
curl --fail http://localhost:8080/actuator/health
curl --fail http://localhost:18000/health/ready
curl --fail http://localhost:8010/health/ready
curl --fail http://127.0.0.1:8088/apisix/status
```

## 8. Run the BPMN workflow demo (PoC)

The demo in `spikes/eoffice-approval` uses a separate Flowable engine and PostgreSQL database. It does not start or integrate the production OpenVie workflow runtime.

```bash
cd spikes/eoffice-approval
export FLOWABLE_REST_PASSWORD='change-this-local-demo-password'
export FLOWABLE_DB_PASSWORD='change-this-local-db-password'
docker compose -f compose.yaml up -d
```

Wait until Flowable is available at `http://localhost:18081/flowable-rest/service`. In the first terminal, deploy the BPMN and create demo process instances:

```bash
python scripts/seed_demo.py
```

In a second terminal, from the same directory, export the same environment variables and start the worker:

```bash
python scripts/worker.py
```

Use Flowable REST to inspect tasks and process state. See `spikes/eoffice-approval/README.md` for the task claim/complete procedure and exact endpoints. Verify the result using process variables and worker logs.

**Boundary:** `publish-document` is a stub and does not execute production ingestion. Keep the REST endpoint bound to loopback as configured; never expose it publicly. Stop with `docker compose -f compose.yaml down`. Do not use `down -v` if the demo database must be preserved.

**Distinction:** This is only the standalone engine-evaluation demo. The product-facing approval flow runs embedded inside the main API runtime — no extra Compose stack is required; SLA is configured through `openvie.workflow.*` on the api service, and the runtime flow is described in [Architecture](ARCHITECTURE.md).

## 9. Backup and operations

- **Backup & restore tooling:** `scripts/ops/backup.sh` writes a UTC-timestamped directory with `postgres.dump` (pg_dump), `seaweedfs.tar.gz`, `.env.production.bak`, and a `MANIFEST.txt` holding per-artifact sizes and sha256; `scripts/ops/restore.sh` restores (`pg_restore --clean --if-exists`, volume extraction, env file) and refuses to run without `--yes`.
- **Integrity verification:** `restore.sh` verifies every sha256 in `MANIFEST.txt` before restoring and aborts on mismatch; the recurring drill (restore into a scratch database and assert table/column counts and `flyway_schema_history` row counts) is in `scripts/ops/README.md`.
- **Schedules stay operator-owned:** the platform never runs backups. The runbook ships a copy-pasteable crontab line and a systemd timer alternative; `--keep N` retains the N most recent backups and prunes only directories created by the script under its own naming pattern (without the flag nothing is deleted).
- **Reindexing:** To re-extract knowledge graphs after pipeline updates, trigger Spring's `DocumentReindexCommand` via `app.maintenance.reindex.enabled=true`.

## 10. Edge gateway (Apache APISIX)

APISIX operates standalone on port `8088`:
- `/apisix/status`: Gateway health probe.
- `/realms/*`: Keycloak OIDC realm authentication, rate-limited at 10 r/s (burst 20) matching auth brute-force protection.
- `/resources/*`, `/js/*`: Keycloak static theme and JavaScript assets.
- `/api/v1/auth/*`: Spring Boot (:8080), rate-limited at 5 r/s (burst 10).
- `/api/v1/admin/*`: Spring Boot (:8080), rate-limited at 20 r/s (burst 40); Spring still enforces `ORG_OWNER` per request.
- `/api/v1/*`: Spring Boot (:8080), rate-limited at 50 r/s (burst 100).
- `/admin/*`: `frontend-admin` surface (OIDC client `openvie-admin`).
- `/*`: Next.js web application (:3000).
- `/apisix/prometheus/metrics`: Prometheus metrics endpoint (restricted to loopback/private network callers).
*Note:* Internal endpoints (`:50051`, Qdrant, Redis, Postgres) are not routed through the gateway. Route modifications in standalone YAML mode require `docker compose restart apisix`.

## 11. Monitoring (Prometheus · Alertmanager · Grafana)

The monitoring stack is **optional** and lives in the `monitoring` profile, so a plain `docker compose up` keeps the previous behavior. Enable it with:

```bash
# Production (full stack):
docker compose -f docker-compose.prod.yml --env-file .env.production --profile monitoring up -d

# Development (data infrastructure + monitoring; apps run on the host):
docker compose --profile monitoring up -d
```

- **Prometheus** (`127.0.0.1:${PROMETHEUS_PORT:-9090}`) scrapes:
  - `openvie-api` → `http://api:8080/actuator/prometheus` (prod) or `http://host.docker.internal:8080/actuator/prometheus` (dev, apps on host).
  - `openvie-ai` → `http://ai-api:18000/metrics` (prod) or `http://host.docker.internal:18000/metrics` (dev).
  - the `prometheus` job scrapes itself.
  - `openvie-gateway` → `http://apisix:9080/apisix/prometheus/metrics` (guarded data-plane route; the retired `:9091` exporter is not used).
  Configuration: `monitoring/prometheus/prometheus.yml` (prod) and `monitoring/prometheus/prometheus.dev.yml` (dev); scrape interval is 15 seconds.
- **Alert rules**: `monitoring/prometheus/rules/openvie-alerts.yml` (target down, 5xx error ratio, JVM heap, cache error ratio, Redis errors, chat-model timeouts, retrieval fallbacks).
- **Alertmanager** (`127.0.0.1:${ALERTMANAGER_PORT:-9093}`): `monitoring/alertmanager/alertmanager.yml` ships a single `default` route. **Operator-owned step:** the `default` receiver intentionally has no delivery address — add a webhook/email/Slack integration there so alerts leave the host. An `inhibit_rules` entry lets a `critical` alert mute the `warning` version of the same `alertname` until it resolves.
- **Security:** all three ports bind to `127.0.0.1` only. To reach them remotely, put them behind your own TLS reverse proxy (as with APISIX); never expose them directly to the Internet.

## 12. Upgrade Guide to v1.0.0 & Retrieval Safety Matrix

### A. Mandatory Upgrade Sequence
1. **Full Backup:** Execute `scripts/ops/backup.sh` (Postgres, Qdrant, Kuzu, SeaweedFS).
2. **Flyway Checksum Guard:** Never modify historical migrations `V1` through `V17`. Run API to apply `V18__document_provenance.sql` and `V19__chat_turn_intent.sql`.
3. **Kuzu Source Node Table Update:** Execute DDL adding provenance attributes to `Source`:
   ```cypher
   ALTER TABLE Source ADD document_kind STRING DEFAULT 'USER';
   ALTER TABLE Source ADD source_ref STRING DEFAULT '';
   ```
4. **Legacy System Document Reclassification (W0.7 Backfill):** Run the idempotent backfill command (dry-run first, then execute during maintenance window):
   ```bash
   # Dry-run:
   java -jar api/target/openvie-api-1.0.0.jar --app.command.mode=bizapp-provenance-backfill --dry-run
   # Live run:
   java -jar api/target/openvie-api-1.0.0.jar --app.command.mode=bizapp-provenance-backfill
   ```
5. **Post-Upgrade Verification:** Confirm system documents are hidden from UI and excluded from document citations.

### B. Graph Ingest & Retrieval Configuration Matrix

| `GRAPH_EXTRACTION_ENABLED` | `GRAPH_RETRIEVAL_ENABLED` | Operational Behavior |
|---|---|---|
| `true` (default) | `true` (default) | Standard v1.0.0: graph extraction during ingest + hybrid graph retrieval. |
| `true` | `false` | Graph is extracted but skipped during retrieval (wastes ingest compute; use only when prebuilding graph). |
| `false` | `true` | Fast ingest (no LLM extraction); graph retrieval runs with empty/sparse graph results. |
| `false` | `false` | Pure Dense + Sparse retrieval (fastest execution, minimal compute overhead). |

### C. Cache Policy Fingerprinting
- `GRAPH_RETRIEVAL_ENABLED` and `document_kind_policy_version` (`document-kind-v1`) are included in `retrieval_configuration_fingerprint`.
- Toggling graph retrieval or updating exclusion policy automatically invalidates both retrieval cache and semantic answer cache, preventing stale responses across modes.
- `include_system=true` on `/api/v1/documents` is restricted to `ORG_OWNER` for administrative inspection only.
