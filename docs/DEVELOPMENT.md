# Local development

[Documentation index](README.md) · [Project overview](../README.md) · [Deployment](DEPLOYMENT.md)

This guide covers running infrastructure in Docker and the three application tiers on the host machine.

## 1. Prerequisites

| Tool | Requirement |
| --- | --- |
| **OS / Shell** | Linux, macOS, or **Windows 10/11 via WSL2** (POSIX shell + GNU Make inside the WSL distro) |
| **Docker** | Docker Engine + Compose plugin (Linux) or Docker Desktop (macOS; Windows uses the WSL2 backend) |
| **Java** | JDK 21 (bundled Maven wrapper included) |
| **Python** | Python 3.11 or 3.12 |
| **Node.js** | Node.js 22 LTS with npm |
| **Ollama** | Native host installation for GPU/Metal hardware acceleration (see Step 4) |
| **TEI Reranker (optional)** | Docker container (any OS with Docker) or native binary (Apple Silicon) |

#### Quick Windows (WSL2) setup

On Windows 10 22H2 / Windows 11, run **all** commands from this guide inside the Ubuntu WSL2
terminal rather than PowerShell:

```powershell
wsl --install -d Ubuntu-24.04   # from PowerShell (Admin); reboot afterwards
```

1. Inside Ubuntu WSL2, install JDK 21, Python 3.11, Node 22, and Make in the distro (apt,
   sdkman, nvm) — do not use the Windows-native toolchains.
2. Docker Desktop → Settings → General → enable **Use the WSL 2 based engine** so containers
   share the WSL2 distro.
3. Clone the repo into the **WSL filesystem** (e.g. `~/projects/OpenVie`), not under
   `/mnt/c/...`: the Windows mount is far slower for Maven/npm/pytest.
4. Ollama still installs on the **Windows host** (see Step 4); from WSL2 and containers reach
   it at `localhost:11434` / `host.docker.internal:11434` as described.
5. Step 6 runs three applications at once — use **Windows Terminal** to open three Ubuntu WSL2
   tabs (Ubuntu profile from the dropdown) instead of three separate windows.

## 2. Step-by-step setup

### Step 1: Copy configuration files
Initialize environment files without overwriting existing ones:
```bash
test -f .env || cp .env.example .env
test -f api/.env || cp api/.env.example api/.env
test -f rag-chatbot-fastapi/.env || cp rag-chatbot-fastapi/.env.example rag-chatbot-fastapi/.env
test -f frontend/.env.local || cp frontend/.env.example frontend/.env.local
```

### Step 2: Install dependencies
```bash
make -C api deps
make -C rag-chatbot-fastapi setup PYTHON=python3.11
npm --prefix frontend ci
```

### Step 3: Start infrastructure containers
```bash
make -C rag-chatbot-fastapi dev-infra
docker compose ps
```
*Services started:* PostgreSQL (15432), Redis (16379), RabbitMQ (15673/25672), Qdrant (16333), Kuzu Graph (8010), SeaweedFS (18333/18888).

*Starting Keycloak & APISIX for SSO / Gateway verification:*
`dev-infra` skips Keycloak and the gateway by default to save system resources. To run and test SSO flows and gateway routing:
```bash
docker compose up -d keycloak-db keycloak apisix
```
Or start the complete development infrastructure:
```bash
docker compose up -d
docker compose --profile reranker up -d  # plus TEI Reranker (:8082), optional
```
This brings up Keycloak (`:18080`, automatically importing realm `openvie` from `keycloak/realm/openvie-realm.json`) and the APISIX Gateway (`:8088`, routing `/realms/*`, `/resources/*`, `/js/*` → Keycloak, `/api/v1/*` → host Spring `:8080`, `/admin/*` → `:3001`, `/*` → host Next.js `:3000`).

### Step 4: Install Ollama and prepare models
Download and install Ollama natively on the host (for GPU/Metal acceleration):
- **Linux / WSL2:**
  ```bash
  curl -fsSL https://ollama.com/install.sh | sh
  ```
- **macOS:** download from `https://ollama.com/download`, or:
  ```bash
  brew install --cask ollama
  ```
- **Windows:** download the installer from `https://ollama.com/download`, or:
  ```powershell
  winget install Ollama.Ollama
  ```
Verify with `ollama --version` and `http://127.0.0.1:11434`. On Windows,
containers reach Ollama through `host.docker.internal:11434` — if unreachable,
set `OLLAMA_HOST=0.0.0.0` and restart Ollama.

Download the standard weights:
```bash
ollama pull bge-m3
ollama pull hf.co/QuantFactory/Arcee-VyLinh-GGUF:Q4_K_M
ollama cp hf.co/QuantFactory/Arcee-VyLinh-GGUF:Q4_K_M vylinh
ollama rm hf.co/QuantFactory/Arcee-VyLinh-GGUF:Q4_K_M
```

*Enable parallelism and warm memory:*
- Set `OLLAMA_NUM_PARALLEL=4` and `OLLAMA_MAX_LOADED_MODELS=3` in the platform service manager:
  - **Linux (systemd):** create a drop-in with `systemctl edit ollama`, adding
    `Environment="OLLAMA_NUM_PARALLEL=4"` and `Environment="OLLAMA_MAX_LOADED_MODELS=3"`, then
    `systemctl restart ollama`.
  - **macOS (launchd):** `launchctl setenv OLLAMA_NUM_PARALLEL 4` and `launchctl setenv
    OLLAMA_MAX_LOADED_MODELS 3`, then restart Ollama.
  - **Windows:** set system-wide variables and relaunch Ollama (quit the system-tray icon
    first):
    ```powershell
    setx OLLAMA_NUM_PARALLEL 4
    setx OLLAMA_MAX_LOADED_MODELS 3
    ```
- Pin resident weights:
```bash
curl -s -o /dev/null http://127.0.0.1:11434/api/generate -d '{"model":"vylinh","keep_alive":-1}'
curl -s -o /dev/null http://127.0.0.1:11434/api/embed -d '{"model":"bge-m3","input":["warmup"],"keep_alive":-1}'
```

### Step 5: Database migrations
```bash
make -C api migrate
```

### Step 6: Start applications (separate terminals)
```bash
# Terminal 1: Spring Boot business API (:8080)
make -C api dev

# Terminal 2: Python AI service (:18000, gRPC :50051)
make -C rag-chatbot-fastapi dev PYTHON=python3.11

# Terminal 3: Next.js frontend (:3000)
npm --prefix frontend run dev
```
The admin surface (`/admin/*` pages: organization, workspaces, settings,
requiring `ORG_OWNER`) runs on the same `:3000` dev server — e.g.
`http://localhost:3000/admin/organization`. Reason: `next dev` allows a single
instance per directory (`.next/dev` lockfile), so `:3000` + `:3001` cannot run
in parallel from one source tree.

To test the `openvie-admin` OIDC client, use the production build on `:3001` (commands
below). This client has no `:3000` redirect URI in the realm; to use `:3000`, add
`http://localhost:3000/*` to the admin client and update the already-imported realm manually.

The `:3001` separation only takes effect in production (the `frontend-admin`
service in compose) and through the `:8088/admin/*` gateway route. To test the
gateway locally, serve the admin surface from a production build:
```bash
NEXT_PUBLIC_OIDC_CLIENT_ID=openvie-admin npm --prefix frontend run build
PORT=3001 npm --prefix frontend run start
```
(note: this overwrites `.next`; rebuild normally afterwards).

`make -C api dev` generates Java/gRPC code from `proto/` into
`api/target/protobuf/` before compilation. This directory stays separate from
`generated-sources` so incremental Maven builds retain the protobuf sources
and classes.

To access the **dev** server through APISIX/ngrok, set
`NEXT_DEV_ALLOWED_ORIGINS=your-subdomain.ngrok-free.dev` (hostname only, no
`https://`) in `frontend/.env.local`, keep `NEXT_PUBLIC_API_BASE_URL=/api/v1`,
then **restart** Next.js. Run `docker compose up -d apisix` and `ngrok http 8088`;
open the HTTPS URL ngrok provides. Next.js allows `/_next/webpack-hmr`
WebSocket connections only from configured hosts; update the variable and
restart when the tunnel hostname changes. `localhost` and `127.0.0.1` are
already allowed. Do not use a public wildcard in this allowlist.

In `api/.env`, set
`ALLOWED_ORIGIN_PATTERNS=http://localhost:*,http://127.0.0.1:*,https://your-subdomain.ngrok-free.dev`
and restart the Spring API. Login POSTs include an `Origin` header; Spring
returns `403 Invalid CORS request` unless this HTTPS origin is allowed.

## 3. First-run setup and owner recovery

1. Navigate to `http://localhost:3000`. The client detects an uninitialized instance and routes to `/setup`.
2. Fill out organization name, owner credentials, and password (≥12 chars) to initialize `ORG_OWNER` and default workspace.
3. Offline recovery command:
```bash
make -C api recover-owner RECOVER_ARGS="--recover-owner-email=owner@example.com --recover-owner-password=YourSecurePassword123"
```

## 4. Optional local reranker

- **macOS (Apple Silicon, native Metal):**
  ```bash
  brew install text-embeddings-inference
  make -C rag-chatbot-fastapi dev-reranker-native
  ```
- **Linux / WSL2 / Windows (via Docker, needs Docker Engine or Docker Desktop):**
  ```bash
  make -C rag-chatbot-fastapi dev-reranker
  ```
  The first run pulls `ghcr.io/huggingface/text-embeddings-inference:cpu-1.9` and
  downloads the `Alibaba-NLP/gte-multilingual-reranker-base` checkpoint (~1 GB).
  (There is no official native Windows TEI binary — use the Docker route.)
Runs on `127.0.0.1:8082`. Controlled via `DEV_RERANKER_ENABLED` in `make dev`.

## Local OCR (Optional — for strong machines)

OCR is off by default; enable it to exercise the real recognition pipeline on
the dev machine (a 4-core box is fine, tesseract needs no GPU). Install tesseract:

```bash
brew install tesseract tesseract-lang   # macOS (tesseract-lang carries vie)
sudo apt install tesseract-ocr tesseract-ocr-vie tesseract-ocr-eng  # Debian/Ubuntu — also on Windows WSL2
```

Running Python directly on Windows (outside WSL2 — off the recommended path) uses the
UB-Mannheim build instead:

```powershell
winget install -e --id UB-Mannheim.TesseractOCR
```

During setup add the **Vietnamese (vie)** and **English (eng)** language packs; afterwards
`tesseract --list-langs` must list both `vie` and `eng` (the worker invokes tesseract from
PATH). Production needs none of this: the `ai-api` container ships tesseract with
`vie`/`eng` already installed.

Enable in `rag-chatbot-fastapi/.env` (worker — `make -C rag-chatbot-fastapi dev`):

```ini
INGESTION_OCR_ENABLED=true
# Heavy scan backlog: size for the machine (1-16)
INGESTION_OCR_PAGE_CONCURRENCY=4
# Embedded images (.docx/.xlsx + PDF pages with text): enable to test citations
# carrying a page number / sheet name
INGESTION_OCR_EMBEDDED_IMAGES=true
# Higher-quality alternative to tesseract (needs a dedicated GPU and a VLM model):
# INGESTION_OCR_PROVIDER=ollama-vlm
# OCR_VLM_MODEL_ID=your-vlm-model-in-ollama
```

Enable the image upload gate in `api/.env` (Spring): `OCR_UPLOADS_ENABLED=true`.

Verification:
1. Upload a scanned PDF (or a `.png`/`.jpg`) through the UI → the document shows
   the **OCR** badge (`text_source` is `ocr` or `mixed`), also visible in the
   `COMPLETED` event.
2. Upload a `.docx` with images (with `INGESTION_OCR_EMBEDDED_IMAGES=true`) → ask
   about its images citing `[S1]` → the sources panel shows the OCR badge and
   the page estimated from Word page-break markers.
3. Re-upload the same file → the OCR cache skips recognition (fingerprint hit),
   ingestion returns to the usual duration.
4. Comment the variables out again → behavior returns to the byte-identical
   legacy path; the backend checks (`make -C rag-chatbot-fastapi check`) stay
   green under either configuration.

Knob details and ceilings (DPI, megapixels, timeout, 3 consecutive provider
failures): `docs/RETRIEVAL.md` §7.

## Local ASR and video transcription (Optional — for strong machines)

ASR is off by default. On dev machines with 4+ CPU cores or a dedicated GPU, you can enable speech and video transcription for real media testing.

Install `ffmpeg` (required for video demux and openai-compat normalization; standalone audio files with faster-whisper decode natively through bundled PyAV):
- macOS: `brew install ffmpeg`
- Ubuntu/Debian: `apt install ffmpeg`
- Windows: `winget install -e --id Gyan.FFmpeg`

Worker configuration in `rag-chatbot-fastapi/.env`:
```ini
INGESTION_ASR_ENABLED=true
INGESTION_ASR_PROVIDER=faster-whisper
INGESTION_ASR_MODEL_ID=small
INGESTION_ASR_DEVICE=auto
# Enable video ingestion (audio demux + transcription):
INGESTION_VIDEO_ENABLED=true
# Optional video keyframe OCR (requires INGESTION_OCR_ENABLED=true):
# INGESTION_VIDEO_KEYFRAME_OCR=true
```

API configuration in `api/.env` (Spring):
```ini
ASR_UPLOADS_ENABLED=true
VIDEO_UPLOADS_ENABLED=true
# Increase upload limit if testing media > 20 MB (e.g. 100 MB):
DOCUMENT_MAX_SIZE_MB=100
```

Verification:
1. Upload an audio (`.mp3`/`.wav`) or video (`.mp4`) file through the UI → the document shows the **ASR** badge and inline `<audio>`/`<video>` player controls.
2. Ask about spoken content in the file → citations reference `[filename:minute_bucket]` (each page_number corresponds to a 60-second window).
3. Re-upload the same file → the ASR cache skips transcription (fingerprint hit).

Knob details and ceilings (bucket seconds, timeout, cache artifact): `docs/RETRIEVAL.md` §8.

## 5. Verification

| Area | Command |
| --- | --- |
| **Java** | `make -C api test` or `make -C api verify` |
| **Python** | `make -C rag-chatbot-fastapi check PYTHON=python3.11` |
| **Frontend** | `npm --prefix frontend run lint` && `npm --prefix frontend run typecheck` |

### Local SSO Run & First-Run Verification Guide

OpenVie supports Single Sign-On (SSO) via OIDC (Authorization Code flow with PKCE S256) integrated with Keycloak. Follow these steps to verify the SSO workflow on a fresh clone:

#### Step A: Start Keycloak Services
1. Start Keycloak and its dedicated database (or start the full stack including APISIX):
   ```bash
   docker compose up -d keycloak-db keycloak apisix
   ```
   *Note:* Keycloak automatically imports the `openvie` realm from `keycloak/realm/openvie-realm.json` (pre-configured with `openvie-frontend`, `openvie-admin`, and `openvie-backend` clients).
2. Verify Keycloak is ready:
   ```bash
   curl --fail http://localhost:18080/realms/openvie/.well-known/openid-configuration
   ```

#### Step B: Configure Environment Variables
1. In `api/.env`:
   ```ini
   SSO_ENABLED=true
   SSO_ISSUER_URI=http://localhost:18080/realms/openvie
   SSO_FRONTEND_CLIENT_ID=openvie-frontend
   SSO_BACKEND_CLIENT_ID=openvie-backend
   ```
2. In `frontend/.env.local`:
   ```ini
   NEXT_PUBLIC_OIDC_ISSUER=http://localhost:18080/realms/openvie
   NEXT_PUBLIC_OIDC_CLIENT_ID=openvie-frontend
   ```
   *(If accessing via the APISIX gateway on port 8088, set the issuer to `http://localhost:8088/realms/openvie`).*
3. Start the host applications per Step 6 (Spring API `:8080`, Python `:18000`, Frontend `:3000`).

#### Step C: Prepare Matching Accounts
1. **Initialize OpenVie:** Navigate to `http://localhost:3000` (or `http://localhost:8088`). Complete `/setup` to create the initial organization and owner account (e.g. `owner@example.com`).
2. **Create Corresponding Keycloak User:**
   - Open Keycloak Admin Console at `http://localhost:18080` (credentials: `admin` / `change-me-keycloak-admin`).
   - Select the **openvie** realm from the top-left dropdown.
   - Go to **Users** -> click **Add user**:
     - **Username:** `owner` (or `owner@example.com`)
     - **Email:** `owner@example.com` *(must match the email registered in OpenVie)*
     - **Email verified:** toggle **On**
     - Click **Create**.
   - Navigate to the **Credentials** tab -> click **Set password**:
     - **Password:** e.g. `Password123!`
     - **Temporary:** toggle **Off**
     - Click **Save**.

#### Step D: Run SSO First-Run Checks
1. **Sign In:** Open `http://localhost:3000/login` (or `http://localhost:8088/login`), click **Sign in with SSO**.
2. **IdP Authentication:** Browser redirects to Keycloak's login screen. Enter `owner@example.com` and `Password123!`.
3. **Token Exchange:** Keycloak redirects back to `/sso/callback?code=...&state=...`. The frontend validates the one-time PKCE transaction and calls `POST /api/v1/auth/sso/exchange`. Spring API validates the token, links the SSO identity, issues an Access Token, and sets a secure Refresh Token cookie. Browser enters the dashboard.
4. **Session Rehydration:** Refresh the page (F5) — the session is smoothly restored via the refresh cookie.
5. **Sign Out:** Click Sign out — the application clears local session and returns to login.
6. **Rejection Handling:** Attempting to log in with a Keycloak account whose email is not registered in OpenVie is rejected with `SSO_UNKNOWN_EMAIL`. The frontend never auto-provisions accounts.
## 6. Troubleshooting

- **Port conflicts:** Terminate existing processes on 18000 or 50051 before starting `make dev`.
- **Windows (WSL2):** run the POSIX commands in this guide (`make`, `lsof`, `curl`, `chmod`…) from the Ubuntu WSL2 terminal; if `lsof` is missing, `sudo apt install lsof`. To find a port grabber on the Windows host use PowerShell: `netstat -ano | findstr :18000` (adjust the port). Containers reach the Windows-host Ollama via `host.docker.internal` (Step 4).
- **Database connectivity:** Check container health via `docker compose ps`. Service-level `.env` files must reference `localhost` ports rather than container names.
- **Graceful shutdown:** Stop host applications with `Ctrl-C`, then bring down containers with `make -C rag-chatbot-fastapi dev-down`. Avoid `docker compose down -v` to prevent volume loss.

## 7. Development vs Production

- **Development:** `docker-compose.yml` (via `make dev-infra`) runs stateful databases only; applications run directly on the host with live reload.
- **Production:** `docker-compose.prod.yml` containerizes the entire stack (data, backend, AI, frontend, APISIX) in a single deployment. See [DEPLOYMENT.md](DEPLOYMENT.md).
