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

package com.openvie.api.integration.api;

import com.openvie.api.tenant.api.TenantIdentityApi.MembershipSnapshot;

import java.util.List;

/**
 * Published boundary for authenticating an {@code ovk_...} machine credential.
 *
 * <p>The auth filter only needs the live membership behind the key; key
 * storage, hashing, expiry, and usage stamping remain integration concerns.
 */
public interface ApiKeyAuthenticator {

    /**
     * @return the live membership of the key's service user, or {@code null}
     *         when the presented key is missing, expired, revoked, or invalid
     */
    MembershipSnapshot authenticate(String presented);

    /**
     * Full authentication result: live membership plus the optional BizApp
     * scope list. Implementations that predate scopes fall back to an
     * unrestricted key.
     */
    default ApiKeyAuthentication authenticateDetailed(String presented) {
        MembershipSnapshot membership = authenticate(presented);
        return membership == null ? null : new ApiKeyAuthentication(membership, List.of());
    }

    /** Authenticated key principal for one request. */
    record ApiKeyAuthentication(MembershipSnapshot membership, List<String> scopes) {
        public ApiKeyAuthentication {
            scopes = scopes == null ? List.of() : List.copyOf(scopes);
        }
    }
}
