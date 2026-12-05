# Local verification

Date: 2026-12-05  
Branch: `feat/update-docs`  
Environment: Windows 11, JDK 21.0.7, Node 22.19.0, Python 3.11.17 (`conda` env `rag-chatbot`).

## Results

| Check | Command | Result |
| --- | --- | --- |
| Whitespace / conflict markers | `git diff --check` | Pass |
| License headers | `python scripts/license_headers.py --check` | Pass |
| Marketplace manifests | `python scripts/marketplace_validate.py` | 9 templates OK |
| Artifact LICENSE/NOTICE | `python scripts/check_artifact_licenses.py` | Pass |
| Java test suite | `make -C api test` | 763 tests, 0 failures, 0 errors |
| Python lint | `make -C rag-chatbot-fastapi lint PYTHON_MODE=conda CONDA_ENV=rag-chatbot` | Pass |
| Python typecheck | `make -C rag-chatbot-fastapi typecheck PYTHON_MODE=conda CONDA_ENV=rag-chatbot` | 119 files, no issues |
| Python tests | `make -C rag-chatbot-fastapi test PYTHON_MODE=conda CONDA_ENV=rag-chatbot` | 306 passed, 6 skipped |
| Frontend lint | `npm --prefix frontend run lint` | Pass |
| Frontend typecheck | `npm --prefix frontend run typecheck` | Pass |
| Frontend i18n | `npm --prefix frontend run i18n:check` | Pass |
| Frontend tests | `npm --prefix frontend test` | 51 files, 295 tests passed |
| Frontend production build | `npm --prefix frontend run build` | Pass |
| Playwright E2E | `npx playwright test` after `NEXT_PUBLIC_API_BASE_URL=http://localhost:3100/api/v1 npx next build --webpack` | 24 passed |

## Notes

- The full Java suite needs Redis and RabbitMQ; it was run against the local Compose services on ports `16379` and `15673`.
- The Python environment used the project's `conda` env `rag-chatbot`; OCR/ASR/upload environment overrides were unset so the default-off configuration tests ran against their documented defaults.
- Raw command output is available locally under `.tmp/*-check.log` and is not committed.
- `scripts/check_dependency_licenses.py` invokes the POSIX `api/mvnw` wrapper and could not run under Windows in this environment; the tracked `THIRD_PARTY_LICENSES.md` inventory is present and the artifact license check passes.
