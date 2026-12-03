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

import java.time.LocalDateTime;

/**
 * Invitation preview shown before the invitee sets a password.
 *
 * @param workspaceName the workspace the invitation grants access to
 */
@Schema(description = "Invitation preview shown before the invitee accepts and sets a password.")
public record InvitationValidationResponse(
        @Schema(description = "Invited email address.") String email,
        @Schema(description = "Organization name.") String organizationName,
        @Schema(description = "Workspace the invitation grants access to.") String workspaceName,
        @Schema(description = "Workspace role granted by the invitation.") String role,
        @Schema(description = "Invitation expiry timestamp.") LocalDateTime expiresAt) {}
