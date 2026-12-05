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

import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Optional BizApp scope grammar for machine credentials.
 *
 * <p>An empty or {@code null} list keeps the historical behaviour: the key is
 * bounded only by the workspace role and the manifest RBAC. A non-empty list
 * narrows the key to the declared app kinds/entities:
 * <ul>
 *   <li>{@code *} or {@code bizapp:*} — every BizApp;</li>
 *   <li>{@code bizapp:<kind>} — every entity of one app;</li>
 *   <li>{@code bizapp:<kind>:<entity>} — one entity.</li>
 * </ul>
 */
public final class ApiKeyScopes {

    private static final Pattern SCOPE = Pattern.compile(
            "(\\*|bizapp:\\*|bizapp:[a-z][a-z0-9-]{1,31}(:[a-z][a-z0-9_]{0,63})?)");

    private ApiKeyScopes() {
    }

    /** Validates, trims and de-duplicates a scope list. Empty input stays empty. */
    public static List<String> normalize(List<String> scopes) {
        if (scopes == null || scopes.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String raw : scopes) {
            if (raw == null || raw.isBlank()) {
                throw new IllegalArgumentException("API key scope must not be blank");
            }
            String scope = raw.trim();
            if (!SCOPE.matcher(scope).matches()) {
                throw new IllegalArgumentException("Invalid API key scope: " + scope);
            }
            normalized.add(scope);
        }
        return List.copyOf(normalized);
    }

    /**
     * Whether the scopes allow one app/entity operation. A null entity asks for
     * app-level access and therefore does not match an entity-only scope.
     */
    public static boolean allows(List<String> scopes, String kind, String entity) {
        if (scopes == null || scopes.isEmpty()) {
            return true;
        }
        if (kind == null || kind.isBlank()) {
            return false;
        }
        for (String scope : scopes) {
            if ("*".equals(scope) || "bizapp:*".equals(scope) || ("bizapp:" + kind).equals(scope)) {
                return true;
            }
            if (entity != null && ("bizapp:" + kind + ":" + entity).equals(scope)) {
                return true;
            }
        }
        return false;
    }
}
