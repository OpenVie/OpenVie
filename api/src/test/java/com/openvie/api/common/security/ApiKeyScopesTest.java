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

package com.openvie.api.common.security;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiKeyScopesTest {

    @Test
    void emptyScopesKeepTheKeyUnrestricted() {
        assertTrue(ApiKeyScopes.allows(List.of(), "crm", "leads"));
        assertTrue(ApiKeyScopes.allows(null, "crm", "leads"));
        assertTrue(ApiKeyScopes.allows(ApiKeyScopes.normalize(null), "crm", null));
    }

    @Test
    void appScopeAllowsEveryEntityButNotAnotherApp() {
        List<String> scopes = List.of("bizapp:crm");

        assertTrue(ApiKeyScopes.allows(scopes, "crm", "leads"));
        assertTrue(ApiKeyScopes.allows(scopes, "crm", null));
        assertFalse(ApiKeyScopes.allows(scopes, "leave-request", "leave_requests"));
    }

    @Test
    void entityScopeDoesNotGrantAppLevelOrSiblingAccess() {
        List<String> scopes = List.of("bizapp:crm:leads");

        assertTrue(ApiKeyScopes.allows(scopes, "crm", "leads"));
        assertFalse(ApiKeyScopes.allows(scopes, "crm", "contacts"));
        assertFalse(ApiKeyScopes.allows(scopes, "crm", null));
    }

    @Test
    void wildcardScopesCoverEveryApp() {
        assertTrue(ApiKeyScopes.allows(List.of("*"), "crm", "leads"));
        assertTrue(ApiKeyScopes.allows(List.of("bizapp:*"), "leave-request", "leave_requests"));
    }

    @Test
    void normalizeTrimsAndDeduplicates() {
        assertEquals(List.of("bizapp:crm", "bizapp:leave-request:leave_requests"),
                ApiKeyScopes.normalize(List.of(" bizapp:crm ", "bizapp:crm",
                        "bizapp:leave-request:leave_requests")));
    }

    @Test
    void normalizeRejectsMalformedScopes() {
        assertThrows(IllegalArgumentException.class,
                () -> ApiKeyScopes.normalize(List.of("bizapp:CRM")));
        assertThrows(IllegalArgumentException.class,
                () -> ApiKeyScopes.normalize(List.of("crm")));
        assertThrows(IllegalArgumentException.class,
                () -> ApiKeyScopes.normalize(List.of(" ")));
    }
}
