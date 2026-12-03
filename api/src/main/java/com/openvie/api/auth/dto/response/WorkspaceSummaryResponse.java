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

package com.openvie.api.auth.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.util.UUID;

@Getter
@Builder
@Schema(description = "Workspace available to the authenticated user, used by the workspace switcher.")
public class WorkspaceSummaryResponse {
    @Schema(description = "Workspace id.") private UUID id;
    @Schema(description = "Workspace display name.") private String name;
    @Schema(description = "Workspace slug.") private String slug;
    @Schema(description = "Caller's role in this workspace.") private String role;
    @JsonProperty("isDefault")
    @Schema(description = "True for the workspace marked as the caller's default.") private boolean isDefault;
}
