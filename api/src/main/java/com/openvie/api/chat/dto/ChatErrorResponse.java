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

package com.openvie.api.chat.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Error envelope used by chat resources instead of the generic ApiError body. */
@Schema(description = "Chat error envelope: a stable code, a human-readable message and an optional request id.")
public record ChatErrorResponse(
        @Schema(description = "Structured error details.") ErrorBody error
) {
    @Schema(description = "Stable code, message and request correlation id.")
    public record ErrorBody(
            @Schema(description = "Stable error code, e.g. `SESSION_NOT_FOUND` or `MODEL_PROVIDER_ERROR`.")
            String code,
            @Schema(description = "Human-readable error message.") String message,
            @Schema(description = "Request correlation id, when available.") String request_id
    ) {
    }
}
