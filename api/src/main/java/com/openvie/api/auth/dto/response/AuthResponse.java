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

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
@Schema(description = "Credential pair plus the identity and active workspace resolved from the token.")
public class AuthResponse {
    @Schema(description = "Internal JWT access token.")
    private String accessToken;
    @Schema(description = "Token scheme; always `Bearer`.", example = "Bearer")
    private String tokenType;
    @Schema(description = "Access-token lifetime in seconds.", example = "3600")
    private long expiresIn;         // access token expiry in seconds
    @Schema(description = "Resolved user, organization, active workspace and effective roles.")
    private UserInfo user;

    @Getter
    @Builder
    @Schema(description = "Identity and authorization context carried by the access token.")
    public static class UserInfo {
        @Schema(description = "User id.") private String userId;
        @Schema(description = "Organization id.") private String orgId;
        @Schema(description = "Active workspace id.") private String activeWorkspaceId;
        @Schema(description = "Display name.") private String fullName;
        @Schema(description = "Account email.") private String email;
        @Schema(description = "Organization role: `ORG_OWNER`, `WORKSPACE_ADMIN` or `MEMBER`.") private String orgRole;
        @Schema(description = "Effective role in the active workspace.") private String workspaceRole;
        @Schema(description = "True when the account must rotate its password before normal use.") private boolean mustChangePassword;
    }
}
