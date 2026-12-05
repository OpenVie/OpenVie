# Integrating with the OpenVie core

[Documentation index](README.md) · [Architecture](ARCHITECTURE.md) · [Deployment](DEPLOYMENT.md)

The OpenVie core is headless: every capability is available over HTTP JSON at `/api/v1/**` (plus
internal gRPC for the AI tier). The web app in `frontend/` is only **one** demo application on that
core. An enterprise that wants its own integration can self-host the whole backend and call the API
directly — or reuse the reference app as-is.

## 1. Entry point and identity

- **Base URL:** put a reverse proxy/APISIX in front of `api/`; business routes live under `/api/v1/`.
- **Human (browser):** `POST /api/v1/auth/login` (password) or Keycloak OIDC
  (`/api/v1/auth/sso/exchange`, Authorization Code + PKCE with `clientId`) → JWT access token (Bearer) + refresh token.
- **Server-to-server:** send `Authorization: Bearer <access_token>` and rotate with
  `POST /api/v1/auth/refresh`. The refresh token is read from the `refresh_token` cookie, the
  `X-Refresh-Token` header, or a `{"refreshToken": "..."}` body (`refresh_token` is accepted as a legacy
  alias) — in that order — so a cookie-less client uses the header or body form.
- There is no tenant header: workspace, user, and role are derived server-side from the token and the
  live membership on **every** request.
- **Browser integrations and timeouts:** production CORS allows no browser origin by default (empty
  `CORS_ORIGINS`) — declare the custom UI's origin or proxy same-origin through APISIX. The synchronous
  JSON chat mode waits up to `app.ai.grpc.answer-deadline-seconds` (default 100 s); size the client timeout
  to it, or use SSE to receive drafts earlier.

## 2. API keys (machine-to-machine)

An organization owner (`ORG_OWNER`) creates a key:

```bash
curl -X POST "$BASE/api/v1/admin/api-keys" \
  -H "Authorization: Bearer $ACCESS_TOKEN" -H 'Content-Type: application/json' \
  -d '{"name":"DMS bridge","workspaceId":"<workspace-uuid>","role":"MEMBER"}'
# → 201 {"id":…, "key":"ovk_…", "keyView":{…}}
```

- `key` (`ovk_…`) is shown **once**; only its SHA-256 hash is stored.
- The key authenticates as a real **service member** (a user row plus a workspace membership), so
  every existing authorization rule, audit record, and foreign key applies unchanged — no separate
  code path.
- Use it as `Authorization: Bearer ovk_…`. Revoke with `DELETE /api/v1/admin/api-keys/{keyId}` —
  the key stops authenticating and its service account is suspended immediately.
- List with `GET /api/v1/admin/api-keys` (secrets are always masked; only `keyPrefix` is shown).
- `scopes` (optional) narrows a key to BizApp data: `bizapp:<kind>`, `bizapp:<kind>:<entity>`,
  `bizapp:*` or `*`. An empty/absent list keeps the historical unrestricted behaviour. The auth filter
  rejects out-of-scope `/bizapp*` calls and chat-proposed record actions with `403` before manifest RBAC
  is evaluated.
- `expiresAt` (optional) is enforced on every request. Rotate without downtime by creating the new key,
  deploying it, then revoking the old one.

> Keycloak client-credentials is not an OpenVie API credential: the realm export leaves service accounts
> disabled for `openvie-backend`, and the API accepts only internal JWTs or `ovk_` API keys. Use an API key for M2M.

### 2.1 Replay-safe creates and versioned updates

`POST /api/v1/bizapp-data/{kind}/{entity}` accepts an optional `Idempotency-Key` (8–128 chars). The key is
scoped to one workspace/app/entity and stored as a SHA-256 value:

```bash
curl -X POST "$BASE/api/v1/bizapp-data/customer-feedback/feedback" \
  -H "Authorization: Bearer ovk_…" \
  -H "Idempotency-Key: 7f1c9a2e-4b6d-4c1a-9e0f-3d2b1a0c9e8f" \
  -H 'Content-Type: application/json' \
  -d '{"payload":{"customer_name":"Lan","comment":"Fast delivery"}}'
```

- First call → `201 Created`; replay with the same payload → `200 OK` + `Idempotent-Replay: true`;
  replay with a different payload → `409 Conflict`. Hooks, audit, projection and `record.created`
  run only on the first create.
- A key that points at an archived record is also `409`; use a new key to create a new record.
- Without the header the endpoint keeps its existing non-idempotent behaviour.

`PATCH /api/v1/bizapp-data/{kind}/{entity}/{recordId}` accepts `If-Match` with the `ETag`/`version`
returned by GET, create, or the previous PATCH. A stale token returns `412 Precondition Failed` before
hooks run. Omitting the header keeps last-write-wins; sending it is recommended for every integration.

## 3. Synchronous chat (server-to-server)

Create a session first. The session belongs to the **token's active workspace**: for a user JWT that is
the selected workspace (switch via `POST /api/v1/auth/workspaces/switch`); for an API key it is the
workspace bound to the key at creation time. `knowledge_base_id` is optional; when omitted, the session
uses the workspace's default assistant/KB. When supplied, it must resolve to an active chatbot/KB:

```bash
curl -X POST "$BASE/api/v1/chat/sessions" \
  -H "Authorization: Bearer $ACCESS_TOKEN" -H 'Content-Type: application/json' \
  -d '{"knowledge_base_id":"<kb-uuid>","locale":"vi","metadata":{}}'
# → 200 {"id":…, "chatbot_id":…, "knowledge_base_id":…, "tenant_id":…, "locale":"vi"}
```

The chat endpoint supports two modes on the same pipeline (fingerprint, idempotent replay, scope
validation):

```bash
curl -X POST "$BASE/api/v1/chat/sessions/$SESSION_ID/messages" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H 'Content-Type: application/json' -H 'Accept: application/json' \
  -d '{"content":"Summarize this contract","document_ids":["<doc-uuid>"]}'
# → 200 (final JSON) or text/event-stream: content/reset/complete/error
```

- `Accept: application/json` → wait and return the final answer as JSON (integration mode); the model
  deadline defaults to 100 s.
- Any other `Accept` → stream SSE (`content`/`reset`/`complete`/`error`), exactly as the UI does.
- `document_ids` (at most 20 `COMPLETED` documents of that session's knowledge base) narrows retrieval;
  absent means the whole knowledge base. The field is **snake_case** — a camelCase `documentIds` body
  key is silently ignored (no 400) and the scope stays unselected. Send an `Idempotency-Key` to replay
  the same turn.
- History and teardown: `GET /api/v1/chat/sessions/{id}/messages?limit=50&after=0`
  (paginated by `sequence_number`) and `DELETE /api/v1/chat/sessions/{id}`.

## 4. Webhooks (signed event push)

```bash
curl -X POST "$BASE/api/v1/admin/webhook-endpoints" \
  -H "Authorization: Bearer $ACCESS_TOKEN" -H 'Content-Type: application/json' \
  -d '{"name":"DMS bridge","url":"https://dms.example.com/openvie/hooks","events":["document.status.changed"]}'
# → 201 {"id":…, "secret":"whsec_…", "endpoint":{…}}   (secret shown once)
```

- Known events: `document.status.changed` (ingestion progress), `workflow.started`,
  `workflow.approved`, `workflow.rejected`, `workflow.escalated`, `webhook.test`,
  and the `bizapp.<kind>.record.created|updated|archived|restored|submitted|decided` family
  from the BizApp platform (Tier 3 — see [BIZAPPS.md](BIZAPPS.md)).
- The body is a JSON envelope: `{ "id", "type", "occurred_at", "workspace_id", "data" }`.
  `id` (`X-OpenVie-Event-Id`) is stable per event → use it as the receiver-side dedupe key.
- Signature: header `X-OpenVie-Signature: t=<unix>,v1=<hex>` where
  `v1 = HMAC_SHA256(secret, "<t>.<raw_body>")`. Verify it (and reject stale `t`):

```ts
import { createHmac, timingSafeEqual } from "node:crypto";
const [t, v1] = header.split(",").map((p) => p.split("=")[1]);
const expected = createHmac("sha256", secret).update(`${t}.${rawBody}`).digest("hex");
const ok = Math.abs(Date.now() / 1000 - Number(t)) < 300
  && timingSafeEqual(Buffer.from(v1, "hex"), Buffer.from(expected, "hex"));
```

- Delivery: for `document.status.changed`, the outbox row is written in the same transaction as the domain
  change; workflow/BizApp events are journaled after commit by their bridges. An asynchronous dispatcher
  retries with bounded exponential backoff and then moves the row to `DEAD`:
  `app.webhooks.max-attempts` (5), `backoff-base-seconds` (30), `backoff-multiplier` (4),
  `max-backoff-seconds` (1920), plus `connect-timeout-seconds` (5) and `http-timeout-seconds` (10).
  Inspect with `GET /api/v1/admin/webhook-endpoints/{id}/deliveries`; send a test with
  `POST …/{id}/test`.
- Replay a `DEAD` delivery with `POST /api/v1/admin/webhook-endpoints/{id}/deliveries/{deliveryId}/replay`
  (owner only, `202`). The event id and signed payload stay unchanged, so receivers can keep deduping by
  `X-OpenVie-Event-Id`; `replay_count` and the audit trail record the requeue.
- BizApp events carry `data.record_version`, the record's optimistic-concurrency token. Delivery is
  at-least-once and not globally ordered — ignore an event whose `record_version` is older than the one
  already applied, or fetch the current record before deriving state.
- `DELETE` on an endpoint stops delivery immediately (its outbox rows are discarded by cascade).

## 5. Workflow engine (generic BPMN)

Besides the document-approval flow (`/api/v1/workflow/processes*`), the Flowable engine also exposes a
generic API under `/api/v1/workflow/engine` (workspace-scoped through engine tenancy):

| Task | Route |
| --- | --- |
| Deploy a BPMN 2.0 definition (admin) | `POST /api/v1/workflow/engine/definitions` |
| List definitions | `GET /api/v1/workflow/engine/definitions` |
| Start a process with variables | `POST /api/v1/workflow/engine/processes` |
| List running processes | `GET /api/v1/workflow/engine/processes` |
| History of one process | `GET /api/v1/workflow/engine/history/processes/{processId}` |
| Generic task inbox | `GET /api/v1/workflow/engine/tasks` |
| Claim / complete a task | `POST /api/v1/workflow/engine/tasks/{taskId}/claim` · `/complete` |

Tasks belonging to the document-approval flow are **refused** for raw claim/complete (409) so an
integrator cannot bypass the document journal.

## 6. Rate limits and kill-switches

- The edge (APISIX) limits per route; inside the API, **authenticated** traffic is counted per
  `tenant:user` in Redis — `app.rate-limit.consumer-requests-per-minute` (default 600/min) — returning
  `X-RateLimit-Limit`/`X-RateLimit-Remaining` and `429` + `Retry-After` at the ceiling. It fails open
  when Redis is unavailable.
- Public traffic has its own limit (`app.rate-limit.public-requests-per-minute`).
- Behavioral kill-switches: `WEBHOOKS_ENABLED=false` (stop outbound delivery while the outbox keeps
  journaling — no data loss), `WEBHOOKS_DISPATCH_INTERVAL_MS`, `CONSUMER_RATE_LIMIT_PER_MINUTE`.

## 7. Self-host notes

- Configuration, secrets, and the prod profile: see [DEPLOYMENT.md](DEPLOYMENT.md); production disables
  Swagger UI (`/v3/api-docs` → 404) — use the dev/test spec to generate SDKs.
- AI gRPC (`:50051`) is an internal surface; production uses mTLS, dev defaults to plaintext. Client
  applications should call HTTP `/api/v1/**`.

## 8. Postman Collection

A ready-to-import Postman collection with configured environment variables (`baseUrl`, `token`, `workspaceId`, `sessionId`) is provided at:
[`contracts/postman/openvie_integration.postman_collection.json`](../contracts/postman/openvie_integration.postman_collection.json).
It covers all integration scenarios: Authentication, Machine Credentials (M2M API Keys), Document Chat (session creation, Sync JSON & SSE, history, session close), Signed Webhooks, and Flowable L2 BPMN Workflow Engine operations.
The admin screen [`/admin/organization/api-keys`](../frontend/src/app/[locale]/(admin)/admin/organization/api-keys/page.tsx) (ORG_OWNER only) provides list/create/revoke in the UI; the secret is still shown exactly once after creation.

## 9. Lakehouse Analytical Queries (DuckDB OLAP)

The Lakehouse architecture decouples operational transaction processing (PostgreSQL) from cold analytical queries:
- **Partitioned storage:** Snappy-compressed Parquet stored in SeaweedFS S3 (`lakehouse/tenants/{tenant_id}/{dataset}/year={YYYY}/month={MM}/`).
- **Query engine:** Embedded DuckDB executing OLAP aggregate SQL directly over Parquet partitions without impacting the operational database.
- **API endpoints:**

| Operation | Route |
|---|---|
| Check Lakehouse / DuckDB engine status | `GET /api/v1/analytics/lakehouse/health` |
| Execute read-only analytical SQL (tenant-scoped) | `POST /api/v1/analytics/lakehouse/query?dataset=chat_analytics` |
| Aggregated Chat & LLM Token analytics | `GET /api/v1/analytics/lakehouse/chat` |
| Document ingestion volume & format metrics | `GET /api/v1/analytics/lakehouse/documents` |
| Security, audit trail & access metrics | `GET /api/v1/analytics/lakehouse/audit` |
| Workflow approval progress & SLA metrics | `GET /api/v1/analytics/lakehouse/workflows` |

## 10. Conversational App Management & Document Provenance (v1.0.0)

Version `v1.0.0` introduces conversational app endpoints and additive proto fields (strictly SemVer 1.0 additive):

| Method | Path | Required Role | Description |
|---|---|---|---|
| `POST` | `/api/v1/chat/actions/execute` | `ORG_OWNER` (install/uninstall) | Executes interactive install/uninstall action cards proposed in chat. Authoritative DB lookup; replay-safe. Record actions follow manifest RBAC. |
| `POST` | `/api/v1/bizapps/drafts/from-chat` | `ORG_OWNER` | Drafts a new `bizapp.v1` application manifest from recent session turns. Never auto-installed. |
| `GET` | `/api/v1/bizapps/installed-summary` | `MEMBER+` | Deterministic installed app summary for UI/metrics (never injected into raw RAG prompts). |
| `GET` | `/api/v1/documents?knowledgeBaseId=<kb-uuid>&include_system=false` | `MEMBER+` | Lists documents in one KB; `knowledgeBaseId` is required. `include_system` defaults to `false` (hiding system docs); `true` is owner-only. |

**gRPC Wire Protocol:**
- `GenerateAnswerRequest` adds field: `repeated string excluded_document_kinds = 15;`. An empty list preserves 100% byte-neutral behavior; passing `["BIZAPP_RECORD", "BIZAPP_DIGEST"]` ensures system documents never contaminate document answers.
