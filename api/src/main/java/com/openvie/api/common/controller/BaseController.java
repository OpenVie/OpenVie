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

import com.openvie.api.common.security.ApiKeyScopes;

import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.AccessDeniedException;

/**
 * Reads the request scope established by JwtAuthFilter. Every value here is
 * re-resolved from the database on each request; nothing is trusted straight
 * from a token.
 */
public abstract class BaseController {

  protected UUID getTenantId(HttpServletRequest request) {
    return UUID.fromString((String) request.getAttribute("tenantId"));
  }

  protected UUID getUserId(HttpServletRequest request) {
    return UUID.fromString((String) request.getAttribute("userId"));
  }

  /** Workspace role of the caller: WORKSPACE_ADMIN or MEMBER. */
  protected String getRole(HttpServletRequest request) {
    return (String) request.getAttribute("role");
  }

  /** Organization owners act with admin authority inside workspaces they hold. */
  protected boolean isWorkspaceAdmin(HttpServletRequest request) {
    return "WORKSPACE_ADMIN".equals(getRole(request));
  }

  protected UUID getOrgId(HttpServletRequest request) {
    return UUID.fromString((String) request.getAttribute("orgId"));
  }

  protected String getOrgRole(HttpServletRequest request) {
    return (String) request.getAttribute("orgRole");
  }

  /**
   * The role a manifest RBAC fence sees: owners act as {@code ORG_OWNER},
   * everyone else with their workspace role.
   */
  protected String getManifestRole(HttpServletRequest request) {
    return "ORG_OWNER".equals(getOrgRole(request)) ? "ORG_OWNER" : getRole(request);
  }

  /** BizApp scopes of an API-key principal; empty means unrestricted. */
  protected List<String> getApiKeyScopes(HttpServletRequest request) {
    Object value = request.getAttribute("apiKeyScopes");
    if (!(value instanceof List<?> list)) {
      return List.of();
    }
    return list.stream().map(String::valueOf).toList();
  }

  /** Rejects an API key that is scoped away from one app. */
  protected void requireAppScope(HttpServletRequest request, String kind) {
    if (!ApiKeyScopes.allows(getApiKeyScopes(request), kind, null)) {
      throw new AccessDeniedException("API key is not scoped to app " + kind);
    }
  }

  /** Rejects an API key that is scoped away from one app entity. */
  protected void requireEntityScope(HttpServletRequest request, String kind, String entity) {
    if (!ApiKeyScopes.allows(getApiKeyScopes(request), kind, entity)) {
      throw new AccessDeniedException("API key is not scoped to " + kind + "/" + entity);
    }
  }

}
