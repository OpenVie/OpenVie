# OpenVie source and distribution boundary

[Project overview](../README.md) · [Architecture](ARCHITECTURE.md) · [Local development](DEVELOPMENT.md)

**Release status:** OpenVie source is publicly released at
[github.com/OpenVie/OpenVie](https://github.com/OpenVie/OpenVie) under Apache-2.0. This document
describes the repository's licensing and distribution boundary; security reporting and
contribution guidance live in [SECURITY.md](../SECURITY.md) and [CONTRIBUTING.md](../CONTRIBUTING.md).

## Repository boundary

This directory is the **open-source application repository**. Its application source is
licensed under [Apache License 2.0](../LICENSE), with attribution in [NOTICE](../NOTICE).
Anyone may self-host, fork, or offer hosting under that license; nothing in this repository is
conditional on a separate service, subscription, or agreement. This repository does not grant
any hosted service or service-level agreement, and no separate proprietary enterprise code is
included here.

The Apache license does not grant rights to the OpenVie name or logo as a trademark beyond
customary origin attribution. Dependencies, container images, hosted services, model weights,
and datasets retain their own licenses. Model IDs in configuration do not bundle or license the
weights.

## Self-hosting boundary

Start with [local development](DEVELOPMENT.md) for a non-production stack. Spring Boot owns
authoritative organization and workspace identity, authorization, chat, and PostgreSQL state. FastAPI owns
retrieval and derived indexes; RabbitMQ, SeaweedFS, Qdrant, Kuzu, Redis, and configured model
services supply the other runtime dependencies. [Deployment](DEPLOYMENT.md) describes a
single-host self-installation; it is operator guidance, not a certification of any kind.
Operator-specific deployment workflows are intentionally **not** in this repository;
`.github/workflows/ci.yml` runs checks only. Configure your own secret manager, deployment
approvals, backups, recovery, domain, and provider agreements.

The delivered example configuration uses local Ollama generation and embedding. Pointing the
model adapter at an external OpenAI-compatible endpoint is an operator choice, and tenant
excerpts would then cross that provider boundary. For regulated workloads review residency,
retention, procurement, threat models, and legal basis.

## Generated build artifacts

| File path | Upstream origin | License | Modification note |
| --- | --- | --- | --- |
| `frontend/public/pdf.worker.min.mjs` | `pdfjs-dist` 6.4.299 (Mozilla PDF.js) | Apache-2.0 | Generated at build time by `frontend/scripts/prepare-pdf-worker.mjs`; not committed and ignored by `frontend/.gitignore`. |

## Security reports and contributions

Report vulnerabilities through the **Report a vulnerability** button on the repository's Security
tab (private report); do not open a public issue. See [SECURITY.md](../SECURITY.md) for what to
include. Patch workflow, license headers, image pins, and the dependency policy live in
[CONTRIBUTING.md](../CONTRIBUTING.md).
