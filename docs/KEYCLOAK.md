# Keycloak OIDC basic configuration

This guide covers configuring and operating Keycloak OIDC as the identity provider for OpenVie. The system supports two login paths: traditional password login and single sign-on (SSO) through Keycloak OIDC (Authorization Code flow with PKCE S256).

## Services and storage

* **keycloak:** Keycloak 26.3.3, automatically imports the realm configuration from `keycloak/realm/openvie-realm.json`.
* **keycloak-db:** a dedicated PostgreSQL database for Keycloak, keeping Keycloak tables separate from the OpenVie application database.
* The development environment uses `127.0.0.1:18080`.
* In production, the container port also listens only on the host loopback. Put a TLS-terminating reverse proxy in front of Keycloak; never expose the HTTP port directly to the Internet.

Realm import is idempotent: Keycloak imports only when the realm does not exist. Editing the JSON file does not overwrite an existing realm. To try a fresh import in development, use a disposable database volume; deleting the volume also deletes all Keycloak data.

## Starting the development environment

1. Create the local configuration file (without overwriting an existing one):

   ```bash
   test -f .env || cp .env.example .env
   ```

2. Change `KEYCLOAK_ADMIN_PASSWORD` and `KEYCLOAK_DB_PASSWORD` in `.env` on a shared machine. The defaults are for development only.
3. Start only the identity provider services:

   ```bash
   docker compose up -d keycloak-db keycloak
   docker compose ps keycloak-db keycloak
   docker compose logs -f keycloak
   ```

4. Open `http://localhost:18080`. The admin console account is `KEYCLOAK_ADMIN` / `KEYCLOAK_ADMIN_PASSWORD`.

## Production configuration

1. Copy `.env.production.example` to `.env.production` and replace every sample secret with your own value. Restrict file permissions (for example, `chmod 600`).
2. Set `KEYCLOAK_PUBLIC_URL` to the public HTTPS URL served by the reverse proxy, for example `https://example.com`. Configure the proxy to forward the original host and protocol through the `X-Forwarded-*` headers to Keycloak. To enable SSO, set `SSO_ENABLED=true`, set `SSO_ISSUER_URI=<KEYCLOAK_PUBLIC_URL>/realms/openvie`, and keep `SSO_FRONTEND_CLIENT_ID`/`SSO_ADMIN_CLIENT_ID` aligned with the client ids in the realm.
3. Before the first import, update the redirect URIs and web origins of both frontend clients (`openvie-frontend`, `openvie-admin`) in the realm JSON file with the real production URL. Do not use an overly broad `*` wildcard for production redirect URIs.
4. Start the production system:

   ```bash
   docker compose -f docker-compose.prod.yml --env-file .env.production up -d --build
   ```

The Keycloak HTTP port listens only on the host's `127.0.0.1:${KEYCLOAK_PORT}`. TLS termination is delegated to the operator's reverse proxy by default.

## Basic realm and client configuration

Realm: `openvie`

| Client ID | Type | Purpose |
|---|---|---|
| `openvie-frontend` | Public OIDC client | Browser login using Authorization Code flow with PKCE S256 |
| `openvie-admin` | Public OIDC client | Admin UI (`/admin/*`, port 3001): Authorization Code flow with PKCE S256, separate from the main application |
| `openvie-backend` | Confidential OIDC client | Placeholder for server-to-server flows; service accounts/client-credentials are disabled in the realm export; the secret is not hard-coded in the realm JSON file |

The realm roles are created up front for later identity mapping:

* `ORG_OWNER`
* `WORKSPACE_ADMIN`
* `MEMBER`

## Redirect URIs and web origins

After import, the frontend client has these redirect URI patterns:

* `http://localhost:3000/*` — local Next.js dev server
* `http://localhost:8088/*` — local APISIX gateway
* `https://example.com*` — production placeholder; replace it with the real application URL before the first production import

The corresponding web origins are `http://localhost:3000`, `http://localhost:8088`, and `https://example.com`. Replace the production placeholder in both allowlists with the exact production origin. The realm JSON file is the single source of truth; editing only `.env` does not overwrite an imported redirect URI.

After import, the admin client (`openvie-admin`) contains:

* `http://localhost:3001/*` — admin Next.js UI running directly on the local machine
* `http://localhost:8088/admin/*` — admin UI through the APISIX gateway
* `https://example.com/admin/*` — production placeholder

> **Previously imported realm:** realm import is idempotent and does not overwrite an existing realm, so dev realms created before this version **do not have** the `openvie-admin` client. Create it manually in the admin console with the redirect URIs above, or delete the `keycloak_db_data` volume to import from scratch.

The issuer URL for local development is `http://localhost:18080/realms/openvie`. In production it is `<KEYCLOAK_PUBLIC_URL>/realms/openvie`.

Never put a confidential-client secret in frontend environment variables or commit it to Git. `openvie-backend` is a client reserved for server-to-server flows; its secret is loaded from `SSO_BACKEND_CLIENT_SECRET`, but no code currently uses it, and service accounts remain disabled in the realm export.

Both public clients `openvie-frontend` and `openvie-admin` use PKCE S256. During login, the frontend sends `clientId` to `/api/v1/auth/sso/exchange`; the backend accepts only `SSO_FRONTEND_CLIENT_ID` or `SSO_ADMIN_CLIENT_ID` (default `openvie-admin`) and exchanges the code with that exact client. The API links the identity and maps roles safely.

## Verification

Check Compose interpolation and YAML syntax:

```bash
docker compose config --services
docker compose -f docker-compose.prod.yml --env-file .env.production config --services
```

After starting the dev services, check that the realm endpoint returns JSON:

```bash
curl --fail http://localhost:18080/realms/openvie/.well-known/openid-configuration
```

Expected result: an OpenID Provider JSON document whose issuer is `http://localhost:18080/realms/openvie`. In production, the URL must use the configured public HTTPS domain.

## SSO integration contract (frontend OIDC and backend exchange)

The OIDC flow between the frontend (`openvie-frontend`, `openvie-admin`), the Spring Boot backend (`api/`), and Keycloak:

* `POST /api/v1/auth/sso/exchange` with `{ "code", "codeVerifier", "redirectUri", "clientId" }`. `clientId` is the public client that received the code (`openvie-frontend` or `openvie-admin`); when omitted, the backend uses `SSO_FRONTEND_CLIENT_ID`.
* The backend accepts only the two configured client ids. During the exchange it sends `code_verifier` and uses the exact client that received the code, with no secret; Keycloak rejects an exchange that uses a client different from the one that issued the code.
* The `openvie-backend` secret is reserved for future machine-to-machine use; read it from a server-side environment variable and never commit it.
* Success → `200` + the standard `AuthResponse` (including `user.orgRole`, `user.workspaceRole`, and `activeWorkspaceId`) + the refresh cookie, exactly like `/login`. The `(admin)` route guard and menu read these fields, so the frontend must load the full `user` after SSO, not just keep the token.
* Errors: `404 SSO_UNKNOWN_EMAIL` when the email has no account (the system does not auto-create accounts); `403 SSO_ROLE_UNKNOWN` when no valid realm role is present; `401` when the Keycloak code exchange or token validation fails, SSO is disabled, the account is disabled, or the session is no longer valid; `409` when the email is not verified or the `sub` is already linked to another account; `400` when `clientId` is not in the allowed client list. `SSO_OTP_REQUIRED` is not used yet — reserved for a future TOTP branch.
* After the token exchange, refresh, workspace switching, and logout still use the existing endpoints; there is no separate SSO endpoint.
