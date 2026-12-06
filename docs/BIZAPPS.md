# BizApps — the installable business app platform (Tier 3)

[Documentation index](README.md) · [Architecture](ARCHITECTURE.md) · [Integration](INTEGRATION.md) · [Workflow](WORKFLOW.md)

> Full reference for the `bizapp.v1` manifest: executable blocks, the visual composer,
> declarative reports, knowledge projection for the AI assistant, the runtime API, and the
> limits and real error messages of the current installation. Canonical sources:
> `contracts/bizapp/bizapp.v1.schema.json`, `api/src/main/java/com/openvie/api/bizapp/`
> (validator/executor/composer), and `frontend/src/components/bizapp/composer/`.

## 0. Mental model (TL;DR)

A BizApp is a **declarative business application** running directly on the platform's headless services —
no dedicated backend. All behavior is described by **one JSON manifest** under the frozen `bizapp.v1`
contract:

```mermaid
flowchart LR
    M[Manifest bizapp.v1<br/>entities · blocks · reports · rbac · ui] -->|install| I[Freeze manifest<br/>+ deploy BPMN process]
    I --> R[Runtime<br/>registry / form / timeline / report / assistant]
    R -->|hooks after commit| H[Flowable approval · Notify · Webhook · Connector]
    R -->|projection| K[KB `bizapp-&lt;kind&gt;`<br/>record docs + digest]
    K --> C[Chat with citations]
```

| Surface | Route | Who |
| --- | --- | --- |
| Marketplace + owner console (install/templates/drafts/credentials) | `/admin/apps`, `/admin/apps/compose` | Organization owner |
| Runtime views (registry/form/timeline/report/assistant) | `/apps`, `/apps/{kind}` | Per manifest `rbac` |
| Conversational BizApps (list/install/suggest/create/records) | Workspace chat | Per role |

> **Deployment model:** the OSS self-host build runs **one organization per installation**; `org` in the schema/API is the implicit tenant, not a multi-org UI. The template catalog has **built-in** entries (JSON in the codebase) and **company** entries (that organization's DB).

## 1. Quickstart (10 minutes)

A BizApp is one JSON manifest (`bizapp.v1`) that declares **entities** (the data), **views** (the
screens), **RBAC** (who may read and write), and **blocks** (actions such as approval, report, notify,
webhook, or external call). The platform turns that manifest into a running app at `/apps/{kind}` —
there is no separate backend to deploy.

The Marketplace ships nine apps: CRM, booking, signature request, leave request, expense claim, purchase
request, asset register, vendor register, and internal service desk. The bundled `leave-request` template
also declares an optional `phone` field and hooks its approval block on `onCreate`, so a created leave
request is submitted for approval automatically. This walkthrough builds one it does
not ship — a **customer feedback log** for post-sale feedback. It is not a sales pipeline (CRM) and not
an internal ticket queue (service desk).

### What you will build

One entity with six fields:

| Field | Type | Notes |
| --- | --- | --- |
| `customer_name` | string | personal data |
| `email` | string | personal data |
| `category` | enum | product / service / delivery / other |
| `rating` | number | 1–5 |
| `comment` | string | |
| `received_on` | date | |

Members create and view feedback; admins manage it. The first draft is intentionally a registry + form —
no approval, report, or connector — so the model has little room to go wrong. **What you just built**
below explains the manifest and how to extend it.

### Option A — Draft it in chat

> Requires `ORG_OWNER` and AI drafting enabled (`BIZAPPS_AI_DRAFTING_ENABLED=true`, the default). The
> default drafting model is the small chat model, so keep the first app narrow and review the draft
> before installing. Point drafting at a stronger model with `BIZAPPS_AI_DRAFT_MODEL` when needed
> ([AI model routing](AI_MODEL_ROUTING.md)).

1. Open a **new workspace chat** and paste one of these prompts:

   ```text
   Create an app to log customer feedback. Each entry has the customer name, email, feedback category (product, service, delivery, other), satisfaction rating from 1 to 5, comment, and received date. Employees create and view feedback. I only need the entry form and the feedback list for now — no approval, reports, notifications, or external integrations.
   ```

2. The assistant replies with an **Application Draft** action card. Follow its action — **Create
   Application** (VI: **Tạo ứng dụng**) generates the `bizapp.v1` draft. Once the card reports
   **Executed successfully**, click **Open in Visual Composer** (VI: **Mở trong Visual Composer**)
   to open it at `/admin/apps/compose/{draftId}`. Nothing is installed yet.

3. Review the draft. A green validation panel means the manifest is structurally valid, **not** that it
   matches your request. Check at least:
   - `kind` and `name` match the app you asked for;
   - `category` is an enum with the four options, `rating` is a number, `received_on` is a date;
   - `customer_name` and `email` are marked `pii`;
   - `rbac.write` includes `MEMBER` so employees can create entries;
   - `ui.views` contains `registry:<entity>` and `form:<entity>`.

4. If validation is red or the draft is wrong, fix it in the composer — inspector, canvas, or the
   **JSON** tab — or start over from a Marketplace template. AI never installs a draft automatically.

5. Click **Install** when validation is green (or **Save draft** to return later). Install freezes the
   manifest and routes to `/apps/{kind}`. Members can now create feedback entries.

![Option A in motion: a chat prompt creates the customer-feedback draft, opens it in the Visual Composer, and installs the runtime app](assets/bizapps-quickstart-chat.gif)

*Option A: chat prompt → draft → Visual Composer → installed app.*

### What you just built

| Manifest part | In this app | What it controls |
| --- | --- | --- |
| `kind` | `customer-feedback` (the model may choose another slug) | the `/apps/{kind}` route and one installation per workspace |
| `entities` | one entity, six fields | JSONB records validated against the manifest on every write |
| `rbac` | `MEMBER` may write; roles per capability | authorization, re-resolved per request; client roles are never trusted |
| `ui.views` | `registry:<entity>` and `form:<entity>` | the runtime tabs generated from the manifest |
| `conversational` | triggers and action examples | how chat routes a user message to this app |
| `blocks` | none requested | optional executables: approval, report, notify, webhook, external call |

The chat drafter is tuned for entities, fields, RBAC, and the simple workflow blocks; a declarative
**report** is easier to add by hand: open the draft in the composer, drag a **Report** block onto the
entity, and configure a count/average-rating-by-category view without SQL
([§4](#4-declarative-report-views-replaces-raw-sql)). Add an **Approval** block if feedback needs review
before it counts ([§3.1](#31-approval_workitem-at-most-1-per-manifest)); the full block catalog is
[§3](#3-blocks-catalog).

### Option B — Compose manually

1. Open `/admin/apps/compose` (or start from a template with `?template=platform:<kind>`); set the
   Vi/En name and edit the default `records` entity (fields, types, required, PII). The composer exposes
   friendly settings only; deep field options (`maxLen`, `format`, `options`, `optionLabels`, entity
   `knowledge`) go through the **JSON tab** or the inspector's **Additional settings**.
2. Add executable blocks (Approval with 1/2-level preset, Report, Notify, Webhook, External Call).
   Drag entity → block to create a hook (`onCreate`/`onUpdate`/`onDecide` — pick in the edge dialog).
3. Watch the validation panel (debounced 400ms, `POST /api/v1/bizapps/validate`); green = installable,
   red = readable error list. See [§6](#6-visual-composer) for the full composer reference.
4. **Save draft** or **Install** (auto-upgrades when the same `kind` is already active). Install freezes
   the manifest, deploys BPMN, then routes to `/apps/{kind}`.
5. Create records, submit for approval, run reports, chat with the assistant.

## 2. Manifest reference (`bizapp.v1`)

Machine-readable schema: `contracts/bizapp/bizapp.v1.schema.json` (`additionalProperties: false`).
Unknown keys are rejected with corrective hints (`maxLength` → "the contract key is `maxLen`").

### 2.1 Top level

| Key | Shape | Default | Notes |
| --- | --- | --- | --- |
| `schema` | const `"bizapp.v1"` | — | required |
| `kind` | `[a-z][a-z0-9-]{1,31}` | — | unique per workspace; reinstall of same kind → `409` |
| `name` | `{vi, en}` printable ≤200 chars | — | required |
| `version` | int ≥1 | 1 | upgrade takes `max(current+1, requested)` |
| `icon` | string ≤64 | — | label; `/apps` falls back to emoji |
| `storage` | `jsonb` | `jsonb` | `typed` is rejected in this build (every app uses `bizapp_records`) |
| `rbac` | `read/write/delete/approve/submit` → role arrays | see §2.3 | |
| `entities` | 1..20 | — | required |
| `blocks` | ≤40 | — | |
| `conversational` | `{triggers[≤50 ×≤200], description≤2000, actions}` | — | routing hints and action examples |
| `ui` | `{views[≤20], layout}` | — | runtime order + canvas coordinates |

### 2.2 `entities` & `fields`

**Entity**: `name` (`[a-z][a-z0-9_]{0,63}`, unique), `label {vi,en}` (required — the validator rejects an entity without one),
`fields` 1..40, `knowledge`, `hooks`.

**Field**:

| Key | Values | Default | Notes |
| --- | --- | --- | --- |
| `name` | lowercase `[a-z][a-z0-9_]{0,63}` | — | unique per entity; runtime tolerates uppercase but the frozen schema is the contract |
| `type` | `string` `number` `boolean` `enum` `date` `ref` | — | |
| `entity` | declared entity name | — | required for `ref` and must exist |
| `required` | bool | false | blocks create when missing; blocks update only when the key is present but blank |
| `maxLen` | 1..2000 | 1024 for `string` | **not** `maxLength` |
| `format` | `email` `uri` `phone` | — | only `email` is validated server-side today |
| `options` | string list | — | required for `enum`; write matches case-insensitively |
| `optionLabels` | option → `{label, aliases}` | — | display label + slot-extraction aliases |
| `pii` | bool | false | never projected to the knowledge base |
| `label` | `{vi,en}` | field name | used by registry/form/export/assistant |

`date` accepts ISO `yyyy-MM-dd`, `yyyy-MM-ddTHH:mm`, `d/m/y`, and natural language ("today", "tomorrow",
"next Friday", Vietnamese weekday names); times normalize to `HH:mm`.

### 2.3 How `rbac` is enforced

| Capability | Default when omitted | Notes |
| --- | --- | --- |
| `read` | every workspace role | `ORG_OWNER` always reads |
| `write` | workspace admins only | list `MEMBER` to grant write |
| `delete` | workspace admins only | |
| `approve` | workspace admins only | `candidateRole` must be inside this list when declared |
| `submit` | falls back to `write` | or its own list |

The runtime re-derives the manifest role per request; client-provided roles are never trusted. Runtime also
honors `entities[].rbac.write/submit` (emitted by some AI drafts), but the top-level `rbac` is canonical —
the frozen schema does not declare per-entity `rbac`.

### 2.4 `knowledge`

```json
"knowledge": { "project": true, "titleField": "name", "fields": ["name", "amount", "stage"] }
```

Valid only when `rbac.read` covers all three roles (fail-closed); `titleField`/`fields` must exist; `pii`
fields are rejected. Details in §7.

### 2.5 `hooks`

| Hook | Runs after | Notes |
| --- | --- | --- |
| `onCreate` | record created | approval → auto-submit |
| `onUpdate` | record patched | same; a `PENDING` record is not restarted |
| `onDecide` | approval decided | always best-effort; must not target `approval_workitem` |

Targets are hook-capable block ids (`approval_workitem`, `notify`, `webhook_out`, `external_call`) or
`webhook_out:<event>` where the event is declared by a `webhook_out` block. Per event the order is
**approval → external_call → notify/webhook/custom**, so a failure that would roll the transaction back
is never announced afterwards. `external_call` only enqueues a durable job inside the transaction (provider
failures belong to the worker's retry loop); `notify`/`webhook_out` failures are audited and never abort the
write; `onDecide` is fully best-effort. `BIZAPP_HOOK_EXECUTED`/`BIZAPP_HOOK_FAILED` is audited per target.

### 2.6 `ui`

`views` is an array of `"<prefix>:<target>"` (≤20 entries, each ≤100 chars):

| Prefix | Target | Renders |
| --- | --- | --- |
| `registry:` | entity | paged record table, create/edit/archive/submit/export |
| `form:` | entity | same with the create dialog pre-opened |
| `timeline:` | entity | card feed of recent records |
| `report:` | view name | report table (workspace admin) |
| `assistant:` | `assistant` block id | in-app chat panel |

`layout` stores `{x,y}` (±10000) per entity/block id. Invalid references are rejected at validation.

### 2.7 `conversational`

`triggers` and `description` help the semantic router pick this app when the message does not name the kind.
Avoid generic phrases such as "manage".

`actions` (optional) is the **single source of truth** for what a user says to each action. The object accepts
exactly the keys `query`, `detail`, `create`, `update`, `archive`, `submit`; each holds 2–20 examples of at most
200 characters. Examples are user utterances, not field values, and may contain `{field_name}` placeholders —
placeholders are ignored while matching and the slot agent fills the real values from the conversation.

```json
"conversational": {
  "triggers": ["leave request", "time-off request"],
  "description": "Leave request of an employee",
  "actions": {
    "query": ["who is on leave", "leave reason for {employee_name}"],
    "create": ["create leave request for {employee_name}"],
    "submit": ["submit leave request for {employee_name}"]
  }
}
```

Every non-blank chat turn is classified exactly **once** by the intent model, with the action examples of all
installed apps in the prompt; `ManifestActionMatcher` replays those examples deterministically and is only a
fallback for `APP_DATA` and `APP_DETAIL`. Adding an example in the composer changes routing with no code change.

### 2.8 Minimal example

```json
{
  "schema": "bizapp.v1",
  "kind": "asset-request",
  "name": { "vi": "Asset request", "en": "Asset request" },
  "version": 1,
  "storage": "jsonb",
  "rbac": {
    "read": ["ORG_OWNER", "WORKSPACE_ADMIN", "MEMBER"],
    "write": ["WORKSPACE_ADMIN", "MEMBER"],
    "approve": ["WORKSPACE_ADMIN"]
  },
  "entities": [{
    "name": "requests",
    "label": { "vi": "Requests", "en": "Requests" },
    "fields": [
      { "name": "title", "type": "string", "required": true, "maxLen": 200 },
      { "name": "amount", "type": "number" },
      { "name": "stage", "type": "enum", "options": ["NEW", "APPROVED", "REJECTED"] }
    ],
    "hooks": { "onCreate": ["approval1"] }
  }],
  "blocks": [
    { "id": "approval1", "type": "approval_workitem",
      "params": { "bpmnTemplate": "processes/bizapp-single-approval.bpmn20.xml",
                  "candidateRole": "WORKSPACE_ADMIN",
                  "sla": { "reminder": "PT24H", "escalation": "PT48H" } } },
    { "id": "notify1", "type": "notify",
      "params": { "to": ["creator"], "title": "New request", "subject": "Request {{record.title}}" } }
  ],
  "conversational": { "triggers": ["asset request", "equipment request"] },
  "ui": { "views": ["registry:requests", "form:requests", "timeline:requests"] }
}
```

## 3. Blocks catalog

Rules: block `id` unique; hooks target only `approval_workitem` / `notify` / `webhook_out` /
`external_call`. `report`/`knowledge_base`/`assistant` are functional but **not** hook-targetable.
The runtime tabs `registry:`/`form:`/`timeline:` live in `ui.views`, not in the block list.

### 3.1 `approval_workitem` (at most 1 per manifest)

- `bpmnTemplate` must match `processes/<name>.bpmn20.xml`. Bundled: `bizapp-single-approval.bpmn20.xml`,
  `bizapp-two-level-approval.bpmn20.xml`, `eoffice-document-approval.bpmn20.xml`. A missing custom template
  **falls back** to the generic single-approval process (install still succeeds).
- `candidateRole` (default `WORKSPACE_ADMIN`) must be granted by `rbac.approve` when that list is declared.
- `sla.reminder` (default `PT24H`) / `sla.escalation` (default `PT48H`), ISO-8601 strings.
- Install deploys one Flowable process per workspace, key `bizapp-<kind>`, with variables `recordId`,
  `entity`, `appKind`, `workspaceId`, `initiatorId`, `candidateRole`, `reminderDuration`,
  `escalationDuration`.
- Claim/complete run through the **generic engine task inbox**; the terminal delegate writes
  `runtime.approvalStatus = APPROVED | REJECTED` plus `processId`.

### 3.2 `notify`

- `params.to` (required, list): `creator` (the **record's** author, not the acting user) |
  `record.<emailField>` (the string field must be declared on **every entity whose hook targets this block**) | `config.<key>` | literal address.
- `subject`/`title` support `{{record.<field>}}` / `{{<field>}}` placeholders.
- Delivers HTML via the organization's email channel; delivery failures are audited and never roll the
  write back; unresolvable recipients are skipped with a warning.

### 3.3 `webhook_out`

- `params.events` (required): `record.created|updated|archived|restored|submitted|decided` or custom
  `[a-z0-9][a-z0-9._-]{1,62}` kinds.
- The record service publishes an event only when some block declares it; a hook target
  `webhook_out:<event>` publishes `bizapp.<kind>.<event>` immediately at hook time (best-effort).
- Signed HMAC + fan-out happens in the integration module after commit. BizApp payloads carry
  `data.record_version`; owners can replay a `DEAD` delivery without changing its event id
  ([integration §4](INTEGRATION.md#4-webhooks-signed-event-push)).

### 3.4 `external_call`

| Param | Domain | Default | Notes |
| --- | --- | --- | --- |
| `protocol` | `http` \| `mqtt` | `http` | |
| `url` | absolute URL | — | required for `http`; HTTPS unless `allow-http` |
| `method` | `GET|HEAD|POST|PUT|PATCH|DELETE` | `POST` | `GET/HEAD` send **no body** (GET-only APIs must not receive a smuggled POST) |
| `bodyTemplate` | JSON string | — | POST/PUT/PATCH only; `{{record.<field>}}` |
| `responseMap` | key → `/jsonPointer` | — | ≤8 entries; written to `runtime.external.<blockId>` |
| `credentialRef` | vault entry name/id | — | required for HTTP header auth; MQTT credential when set |
| `auth` | `{type: header|hmac|oauth2, …}` | `header` | `hmac` needs `secretRef` (+ optional `header`/`timestampHeader`, default `X-OpenVie-Signature`/`X-OpenVie-Timestamp`); `oauth2` needs https `tokenUrl` + `credentialRef` (`client_id:client_secret`, token cache refreshed at ~80% TTL) |
| `sink` | `{type: field\|record, entity, mapping, dedupeKey}` | `field` | `field` updates the source record (exactly one hook source entity or `schedule.entity`); `record` requires a declared `sink.entity` and `dedupeKey` 1..5 ⊆ `mapping` keys (idempotent upsert) |
| `mapping` | `"<entityField>": "/path"` | — | every target field must be declared |
| `schedule` | `{every, entity, select, limit}` | — | `every` PT30S..P7D; `select` ≤5 declared scalar fields; `limit` 1..500 (50) |
| `timeout` | `{connectMs, readMs}` | 10000/15000 | 100..60000 ms |
| `retry` | `{maxAttempts, backoff}` | 3 / PT10S | 1..10 attempts, PT1S..PT10M backoff, exponential ×2 capped at 10 minutes |
| `egress.allowedHosts` | host list | — | must contain the target host; only **narrows** the installation list |

Security boundaries: the installation must carry `config.allowedHosts` (missing → the connector refuses to
run). Inline secrets (keys ending `password/secret/token/api_key`) are rejected; PEM private keys cannot be
stored; responses are capped at 256 KiB; redirects disabled; DNS/SSRF check blocks loopback/private/
link-local/metadata targets unless `allow-private-hosts`. Each run is a durable job
(`PENDING/RUNNING/SUCCEEDED/DEAD`) audited and metered; retryable failures back off exponentially
(cap 10 min) until `maxAttempts` then `DEAD`.

MQTT: one bounded subscribe per job (`qos` 0|1, `maxMessages` 1..100, `readMs`), always disconnects; the
credential uses the vault `mqtt` format (`username:password`); `tcp://` brokers require
`BIZAPPS_OUTBOUND_ALLOW_HTTP`.

### 3.5 `knowledge_base` & `assistant`

- `knowledge_base`: optional `params.graphExtraction`; creates/returns the dedicated `bizapp-<kind>` KB.
- `assistant`: `params.instructions` is displayed as the assistant panel's guidance; execution is a no-op;
  the tab opens a normal workspace chat session. `params.knowledgeBaseBlock` only draws the canvas edge.

## 4. Declarative report views (replaces raw SQL)

Report views live in a `report` block (`params.views`). Free-form `sql` is forbidden at validation.
View fields:

| Key | Meaning |
| --- | --- |
| `name`, `entity` | required; entity must exist |
| `title` | display metadata (composer produces it) |
| `fields[]` | column list for **list views** (only used when there is no `groupBy`/`metrics`) |
| `groupBy[]` | declared columns to group by |
| `metrics[]` | `{fn: count\|sum\|avg\|min\|max, field?, as}` — `sum/avg` require a `number` field; `count` may omit it |
| `filters[]` | `{field, op, value? / values? / param?}` — `op`: `eq ne in gt gte lt lte contains isnull` (`contains` only on `string` fields); `param` binds a runtime value |
| `orderBy[]` | `{by, dir: asc\|desc}` — `by` must be a declared field or a groupBy/metric alias |
| `limit` | 1..500 (default 100); SQL always `LIMIT`s to this cap |
| `engine` | `postgres` (JSONB columns via `payload->>'field'`, numeric cast `::numeric`) or `lakehouse` (DuckDB) |

The compiler always injects `org_id`, `tenant_id`, JSONB `app_kind`/`entity` plus `status='ACTIVE'`, binds
every user value as a named parameter, and rejects reserved params (`orgId/tenantId/appKind/entityName`).
The source table is fixed by the storage layer; a manifest can never address another table.

Permissions: the report endpoint and the report tab are **workspace-admin only**; the runtime table shows
the **first 6 columns** while export returns **all columns and rows**.

## 5. Runtime views, records, approvals

| View | Behavior |
| --- | --- |
| `registry:` | 20 records per page (`updated_at desc`), refresh, CSV/XLSX export, create, edit, archive (soft), **restore**, **Show archived** toggle, submit (only when the app has an approval block) |
| `form:` | same as registry with the create dialog pre-opened; the form is generated from the manifest so undeclared fields cannot be typed (the API also rejects them) |
| `timeline:` | newest records as cards, first three fields plus a status badge |
| `report:` | report table (admin only), refresh, export |
| `assistant:` | in-app chat panel (§7) |

Record state:

| Field | Values |
| --- | --- |
| `status` | `ACTIVE` \| `ARCHIVED` (soft; no client hard-delete endpoint; retention purge is a server-side job) |
| `archivedAt` / `archivedBy` | archive timestamp/actor; cleared on restore |
| `runtime.approvalStatus` | `PENDING` \| `APPROVED` \| `REJECTED`; `runtime.processId` while running |
| `version` | optimistic-concurrency token; returned as `ETag` and accepted as `If-Match` on PATCH (412 when stale) |

A `PENDING` record **cannot be archived** (409; withdraw first). An `ARCHIVED` record **cannot be edited**
(400; restore first). Restore flips to `ACTIVE`, keeps payload/runtime (decision history stays attributable),
publishes `record.restored` and re-projects the knowledge document (archive deleted it).

Record APIs are fenced by manifest `rbac` plus the manifest role re-derived per request; unknown entities are
404, unknown payload fields 400. Editing a `PENDING` record preserves its process state; editing after a
decision clears it. `POST /bizapp-data/{kind}/{entity}` accepts an optional `Idempotency-Key` (201 first
call, 200 replay, 409 on a different payload); PATCH accepts `If-Match` with the returned `version`.

## 6. Visual composer

Routes: `/admin/apps/compose` (new app; `?template=<platform:<kind>|<uuid>>` starts from a template manifest)
and `/admin/apps/compose/{draftId}`.

Header: back, rename (vi/en title), schema · kind · version · workspace badge, Auto Layout (canvas only),
Save draft, Install (disabled while validation fails), theme + language switcher.

Tabs:

| Tab | Content |
| --- | --- |
| Canvas | palette (left), React Flow canvas, inspector (right) |
| List | entity/block cards: select (opens inspector), delete, add entity |
| JSON | live manifest editor with Format/Copy and instant syntax errors; edits sync into the graph |

Canvas edges:

| Edge | Meaning |
| --- | --- |
| entity → entity (`ref` field) | derived, read-only |
| entity → block (`hook`) | drag to create; each repeated drag adds the next event (`onCreate` → `onUpdate` → `onDecide`); click to change/delete |
| `report` block → entity | derived from views; removing a view from the edge dialog **deletes the view** |
| `external_call` → entity (`schedule`) | dashed, read-only; edit the schedule in the inspector |
| assistant → knowledge base | derived when `params.knowledgeBaseBlock` points at a block |

**Block registry:** `contracts/bizapp/blocks.v1.json` is the single source for types, hookability, palette order and defaults; the backend and composer read the same file. Add a block type there first.

Palette adds one entity or one of seven blocks with safe defaults (report creates a first view for the first
entity, webhook selects `record.created`/`record.updated`, notify defaults to `["creator"]`, approval uses
the single-process preset with `WORKSPACE_ADMIN`, knowledge_base needs no setup and is selectable from the
assistant inspector; adding/editing an assistant ensures its `assistant:<id>` tab in `ui.views`).

Inspector highlights:

- Entity: name, EN label, fields (name/type/required/PII, add/remove). Deep field settings (vi label,
  `maxLen`, `format`, `options`, `optionLabels`, `knowledge`) live in the JSON tab.
- Approval: process preset (single/two-level) + approver role; the two-level flow is explained inline.
- External call: URL, credentialRef; remaining params surface under "Additional settings" (scalar/list/object
  editors for keys the UI does not specialize).
- Notify: recipients, Title, Subject.
- Report: **report builder** (title, entity, list vs summary, fields, metrics + unique aliases, filters,
  sort, limit 1..500; slug name from title; changing the entity resets grouping).
- Webhook: checkbox list of standard events; Knowledge base: "automatic" note.

Validation panel: debounced 400ms `POST /bizapps/validate`; Install stays disabled while red. The response
also carries `issues: [{path, message}]`; the canvas maps `entities.<name>`/`blocks.<id>` to a red node badge and
tooltip while the panel keeps the full list.

Actions: Save draft (`PUT /drafts/{id}`, or `PUT /drafts/new` for the first save), Save as Template (dialog
for name/summary → `POST /marketplace/bizapps`), Install — an already active kind **upgrades in place**
(version bumped, records preserved). Installed-app cards in `/admin/apps` also offer **Save as template**
using the frozen manifest.

**Composer shortcuts:** `Ctrl/Cmd+S` saves the draft, `Ctrl/Cmd+Z` undoes, `Shift+Ctrl/Cmd+Z`/`Ctrl+Y` redoes, `Delete`/`Backspace` removes the selected node/edge (and prunes dependent views/reports/hooks), `Esc` closes the inspector or edge dialog.

## 7. Knowledge projection & assistant

- **Record docs:** entities with `knowledge.project` mirror each record to
  `bizapp__<kind>__<entity>__<recordId>.md` (declared non-`pii` fields only), `document_kind=BIZAPP_RECORD`,
  `source_ref = bizapp:<kind>:<entity>`.
- **Digest:** `bizapp__<kind>__digest.md` renders every declared report view as a Markdown table and is
  rebuilt with a 30-second debounce (`BIZAPPS_PROJECTION_DEBOUNCE_MS`) after record lifecycle events. Record
  events are published **unconditionally** for every API record write; whether a `webhook_out` block exists
  only affects **webhook delivery**, never projection/CDC. Install
  and uninstall write no documents, so they never bump `search_revision` (no `409 KNOWLEDGE_BASE_CHANGED`
  while a chat is streaming).
- **Target KB:** the default is a dedicated `bizapp-<kind>` KB, but chat retrieves only the session chatbot's
  KB (normally the workspace default). Point the installation `config.knowledgeBaseId` at the workspace
  default (`PATCH /bizapps/{kind}/config`) and touch a record to re-project.
- **System-document filtering:** `document_kind` is carried into the Qdrant payload/index; normal chat
  excludes `BIZAPP_RECORD`/`BIZAPP_DIGEST` by default, while app-scoped chat can retrieve records when
  configured.
- **Assistant tab (`assistant:`):** opens a normal workspace chat session; the block's `instructions` show as
  guidance. App scoping depends on the router resolving the app from the message content.
- **Grounding reality:** aggregate answers that must be exact should come from report views (report tab or
  export). Chat answers are top-K retrieval and never scan all records.

Known limitations of the current build:

1. Retrieval is top-K; coverage is not guaranteed; the digest is a text copy of declared views.
2. Writes made through **connectors** do not emit lifecycle events, so the digest/projection can lag until a
   record is updated through the record API.
3. The app assistant tab is not automatically scoped to its app; questions that do not name the app can mix
   documents from other apps.

**Workspace-level isolation:** to keep apps from sharing data, create a dedicated workspace, install only one
app, enable `knowledge.project` on the entities to sync (with `rbac.read` covering all three roles), point
`config.knowledgeBaseId` at that workspace's default KB, and create an API key bound to that workspace
(`POST /api/v1/admin/api-keys`). Chat and API-key traffic then see only that workspace's KB; this is
tenant/workspace isolation, not app scoping — every document in that KB remains retrievable.

## 8. API surface

All paths below are relative to `/api/v1`.

| Method & path | Permission | Description |
| --- | --- | --- |
| `GET /bizapps`, `GET /bizapps/{kind}` | members | installed apps + frozen manifest |
| `GET /bizapps/installed-summary`, `GET /bizapps/installed-anywhere` | members | chat/catalog summary; whether any workspace has an app installed |
| `GET /bizapp-data/{kind}/{entity}` | `rbac.read` | paged records (`page`, `size≤100`, `includeArchived`) |
| `POST /bizapp-data/{kind}/{entity}` | `write` | create a record; optional `Idempotency-Key` (201/200/409) |
| `GET /bizapp-data/{kind}/{entity}/{recordId}` | `rbac.read` | read one record (`ETag` = version) |
| `PATCH /bizapp-data/{kind}/{entity}/{recordId}` | `write` | patch a record; optional `If-Match` (412 when stale) |
| `DELETE /bizapp-data/{kind}/{entity}/{recordId}` | `delete` | archive a record |
| `POST …/{recordId}/restore` | `delete` | restore an archived record |
| `POST …/{recordId}/submit` | `submit` | start approval |
| `POST /bizapps/{kind}/reports/{view}` | workspace admin | run the view (body `{"params": {…}}`) |
| `POST /bizapps/{kind}/reports/{view}/export` | workspace admin | full CSV/XLSX |
| `GET /bizapps/{kind}/entities/{entity}/export` | `rbac.read` | CSV/XLSX records (ACTIVE; `includeArchived=true` adds archived rows, 10 000 cap) |
| `PATCH /bizapps/{kind}/config` | ORG_OWNER | replace install config (`allowedHosts`, `knowledgeBaseId`, …) |
| `POST /bizapps/validate` | ORG_OWNER | stateless manifest validation |
| `POST /bizapps/drafts/generate`, `POST /bizapps/drafts/from-chat` | ORG_OWNER | AI drafting / draft from last 20 chat turns |
| `GET /bizapps/drafts`, `GET/PUT/DELETE /bizapps/drafts/{id}`, `PUT /bizapps/drafts/new` | ORG_OWNER | draft CRUD |
| `GET /marketplace/bizapps`, `GET /marketplace/bizapps/{templateRef}` | members | built-in + company catalog |
| `POST /apps/install`, `POST /apps/{kind}/upgrade`, `DELETE /apps/{kind}` | ORG_OWNER | install / upgrade / soft uninstall |
| `POST /marketplace/bizapps`, `DELETE /marketplace/bizapps/{templateId}` | ORG_OWNER | save / delete company template |
| `GET /marketplace/bizapps/{templateRef}/export`, `GET /marketplace/catalog` | members | read/export templates and catalog |
| `POST /marketplace/bizapps/import`, `POST /marketplace/bizapps/{templateRef}/remix` | ORG_OWNER | import/remix templates |
| `GET/POST /bizapp-credentials`, `DELETE /bizapp-credentials/{credentialId}` | ORG_OWNER | credential vault |

`templateRef` is `platform:<kind>` (crm, booking, signature-request) or a company template UUID.
API keys may carry `scopes` such as `bizapp:<kind>` or `bizapp:<kind>:<entity>`; out-of-scope calls answer
403 before manifest RBAC. See [integration §2](INTEGRATION.md#2-api-keys-machine-to-machine).

## 9. Configuration

| Key (env) | Default | Meaning |
| --- | --- | --- |
| `BIZAPPS_ENABLED` | true | kill-switch: false turns every `/bizapp*` route into 404 |
| `BIZAPP_ENC_KEY` | — | required to store credentials; `openssl rand -base64 32` |
| `BIZAPPS_OUTBOUND_ALLOW_HTTP` | false | allow plain `http://` (dev only) |
| `BIZAPPS_OUTBOUND_ALLOW_PRIVATE_HOSTS` | false | dev escape for loopback/private hosts (mock servers) |
| `BIZAPPS_AI_DRAFTING_ENABLED` | true | disable → AI drafting answers 404 |
| `BIZAPPS_AI_DRAFT_MODEL` / `_FALLBACK_MODEL` | empty | `CompleteJson` model override; empty = AI service default |
| `BIZAPPS_PROJECTION_DEBOUNCE_MS` | 30000 | digest debounce window |
| `BIZAPPS_REMOTE_CATALOG_ENABLED` / `_HOSTS` | false / empty | host allowlist for the remote catalog and URL imports |
| connectors (`enabled` true, `scan-delay-ms` 15000, `worker-delay-ms` 5000, `batch-size` 20) | | scheduler/worker cadence |
| `app.bizapps.connectors.circuit-breaker.*` | enabled true, failure-threshold 5, open-seconds 60 | per-instance fast-fail for a failing connector host |
| `app.retention.workspace-days` / `bizapp-record-days` | 0 (disabled) | purge-eligibility window; workspaces are report-only |
| `app.retention.bizapp-record-purge-enabled` | false | enable hard deletion of expired archived records |
| `app.retention.max-records-per-run` | 200 | purge cap per sweep |
| `app.retention.scan-delay-ms` / `initial-delay-ms` | 86400000 / 300000 | retention sweep cadence |
| `CHAT_BIZAPP_ACTIONS_ENABLED` / `CHAT_BIZAPP_RECORDS_ENABLED` | true | chat kill-switches |
| `CHAT_INTENT_CONFIDENCE_THRESHOLD` / `CHAT_INTENT_CLASSIFY_ALL_TURNS` | 0.75 / false | app intent classifier |

For model selection, evaluation, and rollout for chat, intent, slots, and drafting, see
[AI model routing](AI_MODEL_ROUTING.md).

## 10. Troubleshooting (real error messages)

| Symptom / message | Cause & fix |
| --- | --- |
| `unknown manifest key … "maxLength"` | use `maxLen` |
| `unknown key entities[...].storage` / `fields[...].storage` | `storage` is only valid at the manifest root; remove it from entities/fields. New AI drafts are normalized automatically; legacy stored manifests are repaired by migration V25 |
| `storage: typed is not available in this build` | switch `storage` to `jsonb`; no typed table ships today |
| `entity <name> requires label.vi and label.en` | add an entity `label` (schema requires it) |
| `filter op contains requires a string field, got …` | `contains` is string-only; use `eq`/`in` for enum/number |
| `free-form sql in report view is forbidden` | express it with `groupBy/metrics/filters` |
| `metric sum requires numeric field` | metrics only accept `number` fields |
| `orderBy target x is neither a declared field nor metric alias` | orderBy must be a declared field or alias |
| `entity knowledge projection requires rbac.read …` | grant all three roles in `rbac.read` |
| `unsupported notify recipient` | only `creator` / `record.<string field on the hooking entity>` / `config.<key>` / an email |
| `hook target … cannot run as a lifecycle hook` | only the four hookable block types |
| `approval_workitem cannot run onDecide` | move approval to `onCreate`/`onUpdate` |
| `external_call egress.allowedHosts does not include …` | add the host (or drop `egress`) and ensure the installation `config.allowedHosts` contains it |
| `inline field … looks like a secret` | move the secret to the vault and use `credentialRef` |
| `App <kind> is already installed` | use `POST /apps/{kind}/upgrade` (the composer's Install button does this) |
| `Upgrade removes entity/field` / `changes the type` | upgrades cannot drop or retype data that records already carry |
| `Report views are workspace-admin material` | the report tab/API needs the workbook admin role |
| `Export is limited to 10000 records` | registry cap; narrow the scope before exporting |
| empty report export | the view returned no rows and no derivable headers → the file is intentionally empty |
| chat cannot see app data | set `config.knowledgeBaseId` to the chat KB, touch a record, verify `PROJECTED`; remember top-K is not exhaustive — use reports for exact numbers |
| digest is stale | connector writes emit no events; patch a record to trigger a rebuild |
| chat mixes documents from another app | see limitation §7 |
| `This record is pending approval; withdraw…` | the record is `PENDING`: withdraw the approval before archiving |
| `Archived records must be restored before editing` | call `POST …/{recordId}/restore` first |
| `storage: typed…` / `requires label` / `contains…` | see the top rows of §10 |

## 11. Boundaries & legal (non-goals)

- No string SQL execution, no Text-to-SQL, no DDL derived from manifests.
- No in-process signature/keys custody; e-signature is a recipe delegating to an external provider through
  `external_call`; legal validity belongs to the provider and local law (operators seek their own counsel).
- No auto-install from drafts/templates/imports; every install is an explicit confirmation.
- No detached cryptographic verification for remote templates; v1 anchors trust in the SHA-256 hash inside
  the template envelope/catalog index.

## 12. Restore & retention

- **Workspace:** archive is a soft delete: unreachable, but memberships/slug/documents/app data/KB/index are
  retained. `POST /api/v1/admin/workspaces/{id}/restore` (ORG_OWNER) flips it back to `ACTIVE`; no
  provisioning or re-index runs.
- **BizApp record:** archive sets `ARCHIVED`; `POST …/{recordId}/restore` (manifest `delete`) flips it back to
  `ACTIVE`, publishes `record.restored` and re-projects the knowledge doc/digest. A `PENDING` record must be
  withdrawn before it can be archived.
- **Retention:** `app.retention.workspace-days` / `app.retention.bizapp-record-days` (0 = disabled). The daily
  sweep audits purge-eligible workspaces but never deletes them; record purge runs only when
  `app.retention.bizapp-record-purge-enabled=true` (default false) and removes connector jobs with the row.
- **Legal hold:** `PATCH /api/v1/admin/workspaces/{id}/legal-hold` blocks purge for that workspace regardless
  of age. The record purge query also joins `tenants`, so a held (or archived) workspace never loses records.
- **Rows archived before V24** have `archived_at = NULL`, so they are never purge candidates; restore them
  through the API/UI.
- `TenantStatus.INACTIVE` is reserved for a future read-only pause; this build exposes no transition to it.
- **Workspace hard delete:** reviewed ops runbook only; FKs span documents/chat/KB/workflow/audit, so it is
  never auto-purged.
