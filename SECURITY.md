# OpenVie

## Security policy

Do not post a vulnerability, customer data, production credentials, or a working exploit in a
public issue. Use the **Report a vulnerability** button on this repository's Security tab to
submit a private report.

Include the affected revision, the trust boundary crossed, steps to reproduce with synthetic
data, expected and actual behavior, and whether credentials or tenant data might be exposed.
Do not attach real tenant documents or live keys. There is no guaranteed response time or
supported-version list yet.

For deployments, protect PostgreSQL, Redis, RabbitMQ, Qdrant, SeaweedFS, Kuzu, and inference
services from public access. The development Compose file publishes ports on the host; production
binds internal services to loopback and exposes APISIX as the public entry point — put TLS/ingress
in front of APISIX and do not expose the console/API directly. Review the configured generation
provider before using confidential sources: an external provider may receive document excerpts.
The repository does not certify a deployment for regulated or government data. See
[deployment](docs/DEPLOYMENT.md) and [architecture](docs/ARCHITECTURE.md).
