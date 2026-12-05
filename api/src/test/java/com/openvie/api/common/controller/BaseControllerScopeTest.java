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

package com.openvie.api.common.controller;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BaseControllerScopeTest {

    private final TestController controller = new TestController();

    @Test
    void anUnscopedPrincipalKeepsTheHistoricalAccess() {
        MockHttpServletRequest request = new MockHttpServletRequest();

        assertDoesNotThrow(() -> controller.entity(request, "crm", "leads"));
        assertDoesNotThrow(() -> controller.app(request, "crm"));
    }

    @Test
    void anEntityScopeAllowsOnlyThatEntity() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute("apiKeyScopes", List.of("bizapp:crm:leads"));

        assertDoesNotThrow(() -> controller.entity(request, "crm", "leads"));
        assertThrows(AccessDeniedException.class, () -> controller.entity(request, "crm", "contacts"));
        assertThrows(AccessDeniedException.class, () -> controller.app(request, "crm"));
    }

    @Test
    void anAppScopeAllowsEntitiesButNotAnotherApp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute("apiKeyScopes", List.of("bizapp:crm"));

        assertDoesNotThrow(() -> controller.entity(request, "crm", "leads"));
        assertDoesNotThrow(() -> controller.app(request, "crm"));
        assertThrows(AccessDeniedException.class, () -> controller.entity(request, "leave-request", "leave_requests"));
    }

    private static final class TestController extends BaseController {
        private void entity(MockHttpServletRequest request, String kind, String entity) {
            requireEntityScope(request, kind, entity);
        }

        private void app(MockHttpServletRequest request, String kind) {
            requireAppScope(request, kind);
        }
    }
}
