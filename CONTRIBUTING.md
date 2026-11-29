# OpenVie

## Contributing to OpenVie

OpenVie accepts contributions to the Apache-2.0 application in this repository. Your rights to
use, modify, and distribute the code come from the [Apache License 2.0](LICENSE), not from any
service or agreement.

### Before submitting

- Read [local development](docs/DEVELOPMENT.md), the [architecture](docs/ARCHITECTURE.md),
  and the relevant language-specific guide in `api/` or `rag-chatbot-fastapi/`.
- Open an issue or discussion for changes to public contracts, storage ownership, tenant
  isolation, or model-data handling before writing a large patch.
- Use data, model weights, assets, and code you have permission to contribute. Never include
  customer documents, personal information, API tokens, local `.env` files, or model checkpoints
  in issues, pull requests, tests, or screenshots. Use invented fixtures.
- By submitting a contribution for inclusion, you agree to the contribution terms in section 5
  of the [Apache License 2.0](LICENSE). Ensure your employer or other rights holders authorize it.
  No separate contributor license agreement is required by this repository.

### License headers and image pins

- Every human-authored source file — Java, Python, TypeScript/TSX, protobuf, shell — must carry
  the standard ASF Apache-2.0 header. CI rejects pull requests with missing headers; check
  locally before submitting:

  ```
  python3 scripts/license_headers.py --check
  ```

  The same script can add missing headers (`--add`). Generated artifacts
  (`rag-chatbot-fastapi/app/generated/**`, `frontend/next-env.d.ts`) do not need one and are
  excluded already.
- Container images in `docker-compose*.yml` and CI must pin specific tags, never `latest`.
  Redis is deliberately pinned to 7.2.x: Redis ≥7.4 switched to RSALv2/SSPL, which is not an
  OSI-approved license. Upgrade only after discussion and update [NOTICE](NOTICE).
### Dependency policy & third-party licensing

- **Allowed licenses (ASF Category A):** Apache-2.0, MIT, BSD-2-Clause, BSD-3-Clause, ISC, 0BSD, PostgreSQL, Unlicense, CC0-1.0, Python-2.0.
- **Allowed with NOTICE disclosure (ASF Category B):** MPL-2.0, EPL-2.0, CDDL-1.1 (unmodified, not statically combined).
- **Strictly forbidden:** GPL, AGPL, LGPL (except standalone network-separated services like Grafana or prebuilt libvips used dynamically by Next.js and disclosed in NOTICE), SSPL, RSAL, BUSL, "Commons Clause", or unknown proprietary licenses.
- **No copying from Flowise or any upstream project:** OpenVie reuses architectural patterns only, never code, templates, schemas, icons, or canvas assets. Never copy anything from third-party commercial/enterprise directories (such as `packages/server/src/enterprise` in Flowise which is under a separate commercial license).

### Pull requests

1. Keep changes scoped and explain the user-visible behavior and any compatibility impact.
2. Preserve the Spring/PostgreSQL authoritative business boundary and Python-derived index
   boundary. Never trust a tenant ID supplied by an unauthenticated client.
3. Update contracts and both consumers together for wire-format changes; document new or
   removed capabilities without describing proposed work as shipped.
4. Run the checks appropriate to the touched modules in [local development](docs/DEVELOPMENT.md#5-verification).
   For safety or citation changes, include a test demonstrating the denied and allowed paths.
5. Update relevant documentation and describe any runtime/provider check you could not run.

Report security problems privately, not in a public issue; see [SECURITY.md](SECURITY.md).
