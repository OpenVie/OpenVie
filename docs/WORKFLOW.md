# Workflow — document approval and the BPMN engine

[Documentation index](README.md) · [Architecture](ARCHITECTURE.md) · [Integration](INTEGRATION.md) · [Deployment](DEPLOYMENT.md)

The approval flow runs **embedded in the main API runtime** (`api/`, `workflow` module): the
Flowable BPMN 2.0 engine shares the Spring runtime, the same PostgreSQL database, and the
tenant-scoping rules. The standalone demo stack in `spikes/eoffice-approval` is PoC-only
(see [DEPLOYMENT §8](DEPLOYMENT.md#8-run-the-bpmn-workflow-demo-poc)).

## 1. Document approval process

Sequence: **submit → approve/reject/escalate (level 1) → approve/reject (level 2)** with an
external task per level, an exclusive gateway, and reminder/escalation timers.

| Task                                 | Route                                                                                 |
| ------------------------------------ | ------------------------------------------------------------------------------------- |
| Submit a document for approval       | `POST /api/v1/workflow/processes`                                                     |
| Paged process list + per-process log | `GET /api/v1/workflow/processes` · `GET /api/v1/workflow/processes/{id}/log`          |
| Task inbox; claim / complete         | `GET /api/v1/workflow/tasks` · `POST /api/v1/workflow/tasks/{id}/claim` · `/complete` |
| Read / update organization SLA       | `GET /api/v1/workflow/sla-config` · `PUT /api/v1/workflow/sla-config`                 |

Decision outcomes (APPROVE/REJECT/ESCALATE at level 1; APPROVE/REJECT at level 2) are written
directly onto document state: the `approval_status` column (`PENDING → APPROVED | REJECTED`,
Flyway V8) is updated in the same transaction as the decision, with a full audit log. Frontend
and API read approval state from `documents` itself — no parallel synchronization.

## 2. Sensitivity policy and SLA

- Shared sensitivity policy `SensitivityPolicyService` (single source of truth; the PoC demo
  worker reuses it instead of keeping a separate keyword list).
- SLA lives in `workflow_sla_configs` per organization; defaults are reminder `PT24H` and
  escalation `PT48H`, capped by `maxSlaMinutes = 20160` minutes (14 days) so organizations
  cannot configure unreasonable values. Timers drive
  `WorkflowReminderDelegate` / `WorkflowTimerEscalationDelegate`.

## 3. Side effects tied to decisions

- `WORKFLOW_DECIDED` notification over the configured SMTP channel (`notification` module).
- Signed webhooks: `workflow.started`, `workflow.approved`, `workflow.rejected`,
  `workflow.escalated` (JSON envelope, HMAC-SHA256, outbox + retries — see
  [INTEGRATION §4](INTEGRATION.md#4-webhooks-signed-event-push)).
- Audit log for every claim/complete/escalate action.

## 4. Generic BPMN engine (for other applications)

Beyond the document flow, the engine exposes the generic API `/api/v1/workflow/engine` to deploy
any BPMN definition, start processes, use a generic task inbox with claim/complete, and inspect
history — the full route table lives in
[Integration §5](INTEGRATION.md#5-workflow-engine-generic-bpmn). Document-approval tasks are
**rejected** from raw claim/complete via the generic route (`409`) so the document workflow log
cannot be bypassed.
