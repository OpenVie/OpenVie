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

package com.openvie.api.bizapp.controller;

import com.openvie.api.bizapp.dto.BizAppDtos.DraftView;
import com.openvie.api.bizapp.dto.BizAppDtos.GenerateDraftRequest;
import com.openvie.api.bizapp.dto.BizAppDtos.GenerateDraftResponse;
import com.openvie.api.bizapp.dto.BizAppDtos.SaveDraftRequest;
import com.openvie.api.bizapp.dto.BizAppDtos.ValidateManifestRequest;
import com.openvie.api.bizapp.dto.BizAppDtos.ValidationResult;
import com.openvie.api.bizapp.service.BizAppDraftService;
import com.openvie.api.common.controller.BaseController;
import com.openvie.api.common.exception.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import com.openvie.api.bizapp.api.BizAppRuntimeApi;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "BizApp Drafts", description = "AI drafting and visual composer draft operations (ORG_OWNER only)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/bizapps")
@RequiredArgsConstructor
public class BizAppDraftController extends BaseController {
    private final BizAppDraftService draftService;

    @Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private BizAppRuntimeApi.RecentTurnsProvider recentTurnsProvider;

    @Schema(description = "Generate a manifest draft from the recent turns of one chat session.")
    public record DraftFromChatRequest(
            @Schema(description = "Chat session whose recent turns are used as drafting context.",
                    example = "1f0f8f5e-6a1d-4f3d-9a6a-2f6f5f7d8e90")
            @NotNull UUID sessionId,
            @Schema(description = "Optional extra instruction for the drafting model.")
            String hint
    ) {}

    @Operation(summary = "Generate draft from chat history", description = "Drafts a new manifest using conversation turns from chat session (ORG_OWNER only).")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Draft generated and stored."),
            @ApiResponse(responseCode = "400", description = "The session id or hint is invalid.",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Chat session not found.",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @PostMapping("/drafts/from-chat")
    public ResponseEntity<GenerateDraftResponse> generateFromChat(
            @Valid @RequestBody DraftFromChatRequest body,
            HttpServletRequest httpReq
    ) {
        requireOrgOwner(httpReq);
        UUID orgId = getOrgId(httpReq);
        UUID tenantId = getTenantId(httpReq);
        UUID actorId = getUserId(httpReq);
        List<BizAppRuntimeApi.RecentTurn> turns = recentTurnsProvider != null
                ? recentTurnsProvider.fetchRecentTurns(tenantId, actorId, body.sessionId(), 20)
                : List.of();
        List<String> formatted = turns.stream().map(t -> t.role() + ": " + t.content()).toList();
        var resp = draftService.generateDraftFromChat(orgId, tenantId, actorId, body.sessionId(), body.hint(), formatted);
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }
    @Operation(summary = "Stateless manifest validation", description = "Validates a manifest against bizapp.v1 without saving.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Validation result; `ok` is false when errors are present."),
            @ApiResponse(responseCode = "400", description = "The request body is not a manifest object.",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @PostMapping("/validate")
    public ResponseEntity<ValidationResult> validate(
            @RequestBody ValidateManifestRequest request,
            HttpServletRequest httpReq) {
        requireOrgOwner(httpReq);
        return ResponseEntity.ok(draftService.validateStateless(request.manifest()));
    }

    @Operation(summary = "Generate manifest draft via AI", description = "Drafts a new manifest using the configured LLM.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Draft generated and stored."),
            @ApiResponse(responseCode = "400", description = "The prompt or base template is invalid.",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @PostMapping("/drafts/generate")
    public ResponseEntity<GenerateDraftResponse> generateDraft(
            @Valid @RequestBody GenerateDraftRequest request,
            HttpServletRequest httpReq) {
        requireOrgOwner(httpReq);
        var resp = draftService.generateDraft(getOrgId(httpReq), getTenantId(httpReq), getUserId(httpReq), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }

    @Operation(summary = "List drafts of organization")
    @GetMapping("/drafts")
    public ResponseEntity<List<DraftView>> listDrafts(HttpServletRequest httpReq) {
        requireOrgOwner(httpReq);
        return ResponseEntity.ok(draftService.listDrafts(getOrgId(httpReq)));
    }

    @Operation(summary = "Get one draft by id")
    @GetMapping("/drafts/{id}")
    public ResponseEntity<DraftView> getDraft(@PathVariable UUID id, HttpServletRequest httpReq) {
        requireOrgOwner(httpReq);
        return ResponseEntity.ok(draftService.getDraft(getOrgId(httpReq), id));
    }

    @Operation(summary = "Save or update a draft (from canvas or editor)")
    @PutMapping("/drafts/{id}")
    public ResponseEntity<DraftView> updateDraft(
            @PathVariable UUID id,
            @Valid @RequestBody SaveDraftRequest request,
            HttpServletRequest httpReq) {
        requireOrgOwner(httpReq);
        SaveDraftRequest reqWithId = new SaveDraftRequest(
                id, request.title(), request.source(), request.manifest(), request.meta());
        return ResponseEntity.ok(draftService.saveDraft(getOrgId(httpReq), getTenantId(httpReq), getUserId(httpReq), reqWithId));
    }

    @Operation(summary = "Save a brand-new draft (first save from the composer canvas)",
            description = "The body carries no id; the service creates the draft and returns it with its new id.")
    @PutMapping("/drafts/new")
    public ResponseEntity<DraftView> createDraft(
            @Valid @RequestBody SaveDraftRequest request,
            HttpServletRequest httpReq) {
        requireOrgOwner(httpReq);
        return ResponseEntity.ok(draftService.saveDraft(
                getOrgId(httpReq), getTenantId(httpReq), getUserId(httpReq), request));
    }

    @Operation(summary = "Delete a draft")
    @DeleteMapping("/drafts/{id}")
    public ResponseEntity<Void> deleteDraft(@PathVariable UUID id, HttpServletRequest httpReq) {
        requireOrgOwner(httpReq);
        draftService.deleteDraft(getOrgId(httpReq), getTenantId(httpReq), getUserId(httpReq), id);
        return ResponseEntity.noContent().build();
    }

    private void requireOrgOwner(HttpServletRequest request) {
        if (!"ORG_OWNER".equals(getOrgRole(request))) {
            throw new AccessDeniedException("Only the organization owner may manage BizApp drafts");
        }
    }
}
