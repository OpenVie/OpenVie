# AI model routing

[Documentation index](README.md) · [BizApps](BIZAPPS.md)

This page describes the model-selection boundary that is shipped with OpenVie.
Configuration defaults and environment-variable descriptions live in the
[BizApps configuration reference](BIZAPPS.md#9-configuration).

## Shipped routing

| Workload | Model selection | Notes |
| --- | --- | --- |
| Chat and RAG answers | `LLM_MODEL_ID` (the configured 3B model) | Latency-sensitive request path. |
| BizApp intent classification | `LLM_MODEL_ID` | The per-task override is blank by default. |
| BizApp slot extraction | `LLM_MODEL_ID` | The per-task override is blank by default. |
| BizApp manifest drafting and repair | `BIZAPPS_AI_DRAFT_MODEL` | Use a drafting-specific model when configured. |
| Draft retry after validation failure | `BIZAPPS_AI_DRAFT_FALLBACK_MODEL` | Used after the primary drafting model fails validation. |

Intent and slot overrides fall back to `LLM_MODEL_ID` when unset. Drafts retain
the selected model, attempt count, fallback use, and validation result in their
metadata and audit entry. Deterministic manifest validation and normalization
remain in the path for every model.

## Rollout, canary, and rollback

1. Evaluate the current model and each candidate; record validity, semantic
   checks, repair attempts, and latency.
2. Set `BIZAPPS_AI_DRAFT_MODEL` and, if needed,
   `BIZAPPS_AI_DRAFT_FALLBACK_MODEL`. Chat, intent, and slot routing remain on
   `LLM_MODEL_ID` unless explicitly overridden.
3. Canary the drafting model in one environment and compare validation pass
   rate, fallback use, repair attempts, and generation latency.
4. Keep the deterministic validators and normalizers enabled throughout the
   rollout.
5. Roll back by restoring the prior drafting-model environment variables.
