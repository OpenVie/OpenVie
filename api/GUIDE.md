# Java API modular-monolith guide

## The four non-negotiable rules

1. **Cross modules only through `<module>.api` or `<module>.api.event`:** Never import another module's controller, service, repository, entity, or internal DTO.
2. **Synchronous boundaries are capability-focused interfaces:** The `api` package owns commands, results, DTOs, enums, and exceptions. Never leak JPA entities or servlet types.
3. **One module exclusively owns each database table:** No cross-module SQL joins at runtime. Access data via synchronous owner APIs or event projections.
4. **Independent reactions use producer-owned durable events:** Use the durable outbox (`module_event_outbox` / `inbox`) for reliable asynchronous events.

## Allowed dependency graph

```text
tenant       -> ai.api
auth         -> integration.api, tenant.api
chat         -> ai.api, bizapp.api, document.api, tenant.api
document     -> ai.api, integration.api, tenant.api
notification -> tenant.api, tenant.api.event, workflow.api.event
workflow     -> document.api, tenant.api
bizapp       -> ai.api, document.api, integration.api, tenant.api, workflow.api
integration  -> tenant.api
common       -> no business module dependencies
bootstrap    -> wires all modules together
```

## Module catalog and table ownership

| Module | Responsibility | Synchronous boundaries | Owned tables |
| --- | --- | --- | --- |
| `ai` | Model configuration and gRPC inference | `AiInferenceApi`, `ModelConfigurationApi` | `model_config_versions` |
| `auth` | Auth flows, JWTs, workspace switching | REST controllers; consumes `tenant.api`, `integration.api` | `refresh_tokens` |
| `chat` | Playground chat, turns, idempotency | `ChatRuntimeApi`; internally consumes `ai`, `document`, `tenant` | `chat_sessions`, `chat_messages`, `chat_turns` |
| `document` | Document lifecycle, S3, RabbitMQ ingestion | `DocumentApi` | `documents`, `internal_event_outbox`, `internal_event_inbox` |
| `notification` | Notifications, channels, transactional mail | `DeliveryAvailability` | `notifications`, `notification_channels` |
| `tenant` | Orgs, workspaces, users, memberships, KBs | `TenantIdentityApi`, `TenantWorkspaceApi`, `TenantKnowledgeApi` | `organizations`, `tenants`, `users`, `workspace_members`, `invitations`, `knowledge_bases`, `chatbots` |
| `workflow` | Document approval, generic BPMN engine, SLA | `WorkflowRuntimeApi`, `WorkflowTaskContextApi`, `WorkflowDecisionEvent` | `workflow_sla_configs`; Flowable owns `ACT_*`/`FLW_*` |
| `bizapp` | Tier-3 runtime, marketplace, connectors, projection | `BizAppRuntimeApi` | `bizapp_installations`, `bizapp_records`, `bizapp_drafts`, `bizapp_marketplace_templates`, `bizapp_credentials`, `bizapp_connector_jobs` |
| `integration` | M2M API keys, webhook outbox/dispatcher | `ApiKeyAuthenticator`, `WebhookPublisherApi`, `IntegrationSignature` | `api_keys`, `webhook_endpoints`, `webhook_deliveries` |
| `common` | Audit log, module event outbox/inbox, technical infrastructure | No business module dependencies | `audit_logs`, `module_event_outbox`, `module_event_inbox` |
| `bootstrap` | Security, wiring, readiness | None | None |

## Durable module events

- **Producer:** Saves events to `module_event_outbox` within the same business transaction. An outbox relay delivers them synchronously to consumers.
- **Consumer:** Uses synchronous `@EventListener` with `@Transactional(propagation = Propagation.REQUIRES_NEW)` and claims the event in `inboxService.claim("consumer-name")` before execution to guarantee idempotent processing.

## Code placement reference

| Code type | Target location |
| --- | --- |
| Cross-module callable interface | `<module>.api` |
| Boundary command / result / enum | `<module>.api` |
| Published business event | `<module>.api.event` |
| Controller-only DTO | `<module>.dto` |
| JPA Entity / Repository | `<module>.model` or `<module>.repository` |
| Reusable technical infrastructure | `common` |
| Wiring and configuration | `bootstrap` |

## Architecture enforcement

Run ArchUnit tests locally before committing:
```bash
make -C api test
```
`ModularMonolithArchitectureTest` and `TableOwnershipTest` enforce package boundaries and table ownership strictly; violations fail the build.
