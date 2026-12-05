// Copyright 2026 LinkedNodeDigital
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.openvie.api.bizapp.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Wire records of the BizApp surface: marketplace catalog, install lifecycle,
 * runtime rendering, generic record CRUD, and the credential vault.
 */
public final class BizAppDtos {
    private BizAppDtos() {
    }

    @Schema(description = "One catalog entry: built-in (platform) or company-owned.")
    public record TemplateView(
            UUID id,
            @Schema(description = "`platform` for bundled templates, `org` for custom ones.") String source,
            String kind,
            String name,
            String nameVi,
            String summary,
            int version
    ) {
    }

    @Schema(description = "Save the request body as a company template.")
    public record SaveTemplateRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 500) String summary,
            @NotNull Map<String, Object> manifest
    ) {
    }

    @Schema(description = "Install a BizApp from a template id or an inline manifest.")
    public record InstallRequest(
            @Schema(description = "Template to install; `platform:<kind>` or a company template UUID.") String templateRef,
            Map<String, Object> manifest,
            UUID draftId
    ) {
    }

    @Schema(description = "AI draft request: a free-form prompt plus optional locale and base template.")
    public record GenerateDraftRequest(
            @NotBlank String prompt,
            String locale,
            String baseTemplateRef
    ) {}

    /** Machine-readable pointer into the manifest, used to mark composer nodes. */
    @Schema(description = "Validation failure with a manifest path such as `entities[0]` or `blocks[1].params`.")
    public record ValidationIssue(String path, String message) {
    }

    @Schema(description = "Manifest validation result: `ok` plus error strings and structured issue paths.")
    public record ValidationResult(
            boolean ok,
            List<String> errors,
            List<ValidationIssue> issues
    ) {
        /** Keep existing two-argument callers source-compatible. */
        public ValidationResult(boolean ok, List<String> errors) {
            this(ok, errors, List.of());
        }
    }

    @Schema(description = "Generated draft id, manifest, validation result and generation metadata.")
    public record GenerateDraftResponse(
            UUID draftId,
            Map<String, Object> manifest,
            ValidationResult validation,
            Map<String, Object> meta
    ) {}

    @Schema(description = "Stateless validation request; the manifest is not saved.")
    public record ValidateManifestRequest(
            @NotNull Map<String, Object> manifest
    ) {}

    @Schema(description = "Create or update a composer draft; `id` is optional on the PUT /drafts/new path.")
    public record SaveDraftRequest(
            UUID id,
            String title,
            String source,
            @NotNull Map<String, Object> manifest,
            Map<String, Object> meta
    ) {}

    @Schema(description = "Stored composer draft with its manifest, validation and generation metadata.")
    public record DraftView(
            UUID id,
            String title,
            String source,
            Map<String, Object> manifest,
            Map<String, Object> validation,
            Map<String, Object> meta,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {}

    @Schema(description = "Import an `openvie.template.v1` envelope from inline content or a remote URL.")
    public record ImportTemplateRequest(
            String content,
            String url,
            String sha256
    ) {}

    @Schema(description = "Create a draft from an existing template, retaining upstream author/license and appending a change entry.")
    public record RemixRequest(
            String summary
    ) {}

    @Schema(description = "One entry in the remote template catalog index.")
    public record CatalogEntryView(
            String id,
            String name,
            int version,
            String license,
            String url,
            String sha256
    ) {}

    @Schema(description = "One installed app as the mobile/web runtime sees it.")
    public record InstalledAppView(
            String kind,
            int version,
            String nameEn,
            String nameVi,
            String icon,
            String status,
            Map<String, Object> manifest,
            Map<String, Object> config,
            String processKey,
            LocalDateTime installedAt
    ) {
    }

    @Schema(description = "Replace org-level configuration (block bindings such as knowledge-base ids).")
    public record UpdateConfigRequest(Map<String, Object> config) {
    }

    @Schema(description = "Create one manifest-validated record.")
    public record CreateRecordRequest(@NotNull Map<String, Object> payload) {
    }

    @Schema(description = "Patch fields of one record (unknown keys rejected).")
    public record UpdateRecordRequest(@NotNull Map<String, Object> payload) {
    }

    @Schema(description = "Registry view of one record; runtime state is separated from user payload.")
    public record RecordView(
            UUID id,
            String appKind,
            String entity,
            Map<String, Object> payload,
            Map<String, Object> runtime,
            String status,
            UUID createdBy,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            LocalDateTime archivedAt,
            UUID archivedBy,
            @Schema(description = "Optimistic-concurrency token; send it as `If-Match` on PATCH.")
            long version
    ) {
    }

    @Schema(description = "Report view result: named bind params, one JSON row per array element.")
    public record ReportRunRequest(Map<String, Object> params) {
    }

    @Schema(description = "Save one vault entry; the plaintext exists only in this request.")
    public record CreateCredentialRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Schema(description = "`api_key`, `bearer`, `basic`, `oauth2`, `mqtt` or `hmac`.") String format,
            @NotBlank @Schema(description = "Secret plaintext; never echoed back.") String secret,
            @Schema(description = "When `basic`, `oauth2` or `mqtt` carries user:pass as `secret`.") String user,
            @Schema(description = "Optional workspace scope; null keeps the credential organization-wide.") UUID workspaceId
    ) {
    }

    @Schema(description = "Vault entry without secret material.")
    public record CredentialView(UUID id, String name, String format, UUID workspaceId, LocalDateTime createdAt) {
    }

    @Schema(description = "Install result.")
    public record InstallResult(UUID installationId, String kind, int version, String processKey) {
    }
}
