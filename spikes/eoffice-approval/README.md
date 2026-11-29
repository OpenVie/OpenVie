# e-Office document approval BPMN PoC

This standalone demo models the approval workflow with Flowable.

## Contents

- `bpmn/eoffice-document-approval.bpmn20.xml`: executable BPMN model with a sensitivity-assessment external task, an exclusive gateway, level-1 and level-2 candidate groups, reminder/escalation timers, approve/reject outcomes, and external tasks for side effects (audit/publish).
- `data/demo-documents.json`: sample normal and sensitive documents.
- `scripts/worker.py`: external-job worker that imports the existing `sensitive_policy.py` directly. The worker deliberately does not duplicate that file's keyword list or policy version.
- `scripts/seed_demo.py`: deploys the BPMN and starts both sample process instances.
- `tests/test_process_assets.py`: local static tests that check the XML structure and consistency between the seed and the policy.

The sample worker's `publish-document` topic is only a **stub for the demo**: it records the `APPROVED` state and logs where to call OpenVie's real ingestion adapter. It does not upload documents to storage or enqueue a production ingestion job. Reminder/audit side effects are only logged and stored as process variables; production notifications must be wired to the existing notification channels.

## Start the standalone engine

The host needs Docker Compose and Python 3.11+. From this directory, run:

```bash
docker compose -f compose.yaml up -d
```

Wait for Flowable to finish starting. The engine is published at `http://localhost:18081/flowable-rest/service`. This stack uses a dedicated Postgres database on host port `15433`.

For a local demo, set a non-default REST password in the shell before starting Compose and use the same value for the scripts:

```bash
# Bash / Git Bash
export FLOWABLE_REST_PASSWORD='replace-with-a-local-dev-password'
export FLOWABLE_DB_PASSWORD='replace-with-a-local-db-password'
docker compose -f compose.yaml up -d
```

The default credentials exist only for the convenience of a disposable local demo. Do not expose this service to a network and do not reuse these credentials in a real deployment.

## Deploy processes and create the two demo instances

From `spikes/eoffice-approval`:

```bash
python scripts/seed_demo.py
```

The script deploys the BPMN and starts both examples. The default timer variables are `PT24H` and `PT48H`. For a fast timer demo, set shorter ISO-8601 durations **before starting the process instances**, for example `APPROVAL_REMINDER_DURATION=PT1M` and `APPROVAL_ESCALATION_DURATION=PT2M`.

## Start the worker

Open a second terminal in the same directory with `FLOWABLE_REST_PASSWORD` set to the same value:

```bash
python scripts/worker.py
```

The `score-sensitivity` external task calls the repository's shared `is_sensitive_query()` function and stores `sensitive`, `policyVersion`, and `approvalLevel` as process variables. BPMN then routes normal workspace documents to `WORKSPACE_ADMIN`; sensitive documents and documents with `target=shared`/`target=public` go directly to `ORG_OWNER`.

## Demo approval, rejection, claim, and escalation

List the active tasks:

```bash
curl -u "rest-admin:$FLOWABLE_REST_PASSWORD" \
  "http://localhost:18081/flowable-rest/service/runtime/tasks?includeProcessVariables=true"
```

The task candidate groups are `WORKSPACE_ADMIN` and `ORG_OWNER`. To claim a task, POST to `/runtime/tasks/{taskId}` with `{"action":"claim","assignee":"demo-admin"}`. Other eligible group members can still see the task as a fallback through candidate-group task queries; the application must still enforce tenant/workspace membership when serving tasks to real users.

Complete a task with a decision variable. For a level-1 task, `APPROVE` approves, `REJECT` rejects, and `ESCALATE` moves the request to the next level without skipping level 2. For example:

```bash
curl -u "rest-admin:$FLOWABLE_REST_PASSWORD" -H 'Content-Type: application/json' \
  -X POST "http://localhost:18081/flowable-rest/service/runtime/tasks/TASK_ID" \
  -d '{"action":"complete","variables":[{"name":"approvalOutcome","value":"APPROVE","type":"string"}]}'
```

For a rejection, also set `rejectReason` in the task variables. The rejection worker writes a `document-rejected` audit marker. A level-1 task whose escalation timer fires is cancelled and promoted to level 2 after the `overdue, escalated` audit worker runs. The reminder timer is non-interrupting and leaves the level-1 task active.

## Run the local asset checks

From the repository root:

```bash
python -m unittest discover -s spikes/eoffice-approval/tests -v
```

These tests only check the source assets and policy reuse. They are not a substitute for integration tests running against a real Flowable container.

## Security and integration boundaries

- BPMN candidate-group roles are workflow-routing metadata only. They do not replace OpenVie API authorization; before production use, resolve roles and tenant/workspace scope from an authenticated principal, not from client-supplied variables.
- Viewing/claiming tasks by candidate group must be mediated through the application API so users cannot query tasks from another workspace.
- The process stores the policy version and decision level for audit. The engine's current REST setup is for local development only.
- Production still needs to connect the publish step to the existing document ingestion pipeline and wire reminder/escalation events to the existing application notification channels.
- Timer execution requires Flowable's async executor to be enabled. Confirm this setting against the exact container image/version when testing the runtime.
