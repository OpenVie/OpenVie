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

package com.openvie.api.tenant.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

@Schema(description = "Workspace, default knowledge base and default chatbot resolved for the caller's tenant.")
public record TenantWorkspaceResponse(
        @Schema(description = "Tenant/workspace id.") UUID tenantId,
        @Schema(description = "Active knowledge base bound to the workspace.") KnowledgeBaseWorkspace knowledgeBase,
        @Schema(description = "Active chatbot bound to the workspace.") ChatbotWorkspace chatbot
) {
    @Schema(description = "Knowledge base summary.")
    public record KnowledgeBaseWorkspace(
            @Schema(description = "Knowledge base id.") UUID id,
            @Schema(description = "Knowledge base name.") String name,
            @Schema(description = "Knowledge base slug.") String slug,
            @Schema(description = "Default locale.") String defaultLocale
    ) {
    }

    @Schema(description = "Chatbot summary.")
    public record ChatbotWorkspace(
            @Schema(description = "Chatbot id.") UUID id,
            @Schema(description = "Chatbot display name.") String displayName,
            @Schema(description = "Default locale.") String defaultLocale,
            @Schema(description = "Welcome message shown to users.") String welcomeMessage
    ) {
    }
}
