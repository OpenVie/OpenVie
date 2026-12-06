# OpenVie documentation

[Project overview](../README.md) · [Local development](DEVELOPMENT.md)

Start with the guide for your task.

## New developer reading path

1. Read the [project overview and repository map](../README.md).
2. Follow [local development](DEVELOPMENT.md) to configure, start, and check the stack.
3. Read [architecture](ARCHITECTURE.md) for service ownership and cross-service boundaries.
4. Follow the guide for the code you will change:
   - [Java module guide](../api/GUIDE.md): public module contracts, events, and table ownership.
   - [Python module guide](../rag-chatbot-fastapi/GUIDE.md): capability modules, transports, and runtime roles.
   - [Web development and checks](DEVELOPMENT.md#2-step-by-step-setup).
5. Consult the feature reference only when your change needs it.
6. Read the [contributing guide](../CONTRIBUTING.md) and the [licensing and distribution boundary](OPEN_SOURCE.md).

## Guides by task

| I want to... | Read |
| --- | --- |
| Run locally, understand configuration, or execute checks | [Local development](DEVELOPMENT.md) |
| Understand the DX-OS three-tier model, H-P-D-I, and the framework extension surfaces | [Project overview § DX-OS and framework](../README.md#dx-os) |
| Understand service ownership, storage, security, or runtime sequences | [Architecture](ARCHITECTURE.md) |
| Understand document approval, SLA, and decision write-back | [Workflow](WORKFLOW.md) |
| Change document parsing, indexing, models, or retrieval | [Ingestion and retrieval](RETRIEVAL.md) |
| Configure a self-hosted release or plan verification and recovery | [Deployment](DEPLOYMENT.md) |
| Expose one HTTP entry point or rate-limit traffic at the edge | [Deployment §10 — Edge gateway](DEPLOYMENT.md#10-edge-gateway-apache-apisix) |
| Self-host, assess licensing, or fork | [Open-source and distribution boundary](OPEN_SOURCE.md) |
| Configure Keycloak IdP, OIDC clients, and SSO boundaries | [Keycloak configuration](KEYCLOAK.md) |
| Select or evaluate models for chat, intent, slots, and BizApp drafting | [AI model routing](AI_MODEL_ROUTING.md) |
| Integrate your own app with the headless core (API keys, webhooks, synchronous chat, BPMN engine) | [Integration](INTEGRATION.md) |
| Build or customize BizApps, the visual composer, reports, and knowledge projection | [BizApps](BIZAPPS.md) |

## What belongs where

- **Root README:** orientation, current scope, repository map, and links. Not the full API manual.
- **Service guides:** language-specific implementation and module ownership rules. These stay beside the code.
- **Development guide:** setup, configuration sources, command entry points, and local troubleshooting.
- **Topic references:** detailed current behavior, examples, boundaries, and implementation links.

## Naming and branding

OpenVie is the unified product and technical identifier across the platform. Internal packages (`com.openvie.api`),
protobuf contracts (`openvie.ai.v1`), deployment resources, message queues, and service configurations
standardize on `openvie`.
OpenVie application source is Apache-2.0 under LinkedNodeDigital copyright; see
[LICENSE](../LICENSE), [NOTICE](../NOTICE), and the [open-source and distribution boundary](OPEN_SOURCE.md).

## Maintaining these docs

1. Give a topic one canonical home and link to it instead of copying configuration catalogs.
2. Verify current-behavior statements against source, schemas, Makefiles, package scripts, and deployment configuration.
3. Separate implemented behavior, disabled features, and operational requirements.
4. When moving a section, update relative source links, headings, navigation, and inbound links.
5. Verify rendered Markdown, diagrams, and command entry points; report any runtime/provider checks not exercised.

Shared wire-format definitions remain in [`contracts/`](../contracts/) (JSON schemas and fixtures)
and [`proto/`](../proto/) (gRPC). Documentation explains those boundaries; it does not replace their
machine-readable definitions or compatibility checks.
