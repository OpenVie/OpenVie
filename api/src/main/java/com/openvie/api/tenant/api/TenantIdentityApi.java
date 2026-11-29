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

package com.openvie.api.tenant.api;

import com.openvie.api.tenant.api.OrgRole;
import com.openvie.api.tenant.api.WorkspaceRole;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Identity, membership, and account-creation contract owned by the tenant
 * module.
 *
 * <p>Authority is split: an {@link OrgRole} belongs to the organization, a
 * {@link WorkspaceRole} belongs to one workspace through a membership row.
 * Nothing here trusts a caller-supplied workspace; every workspace decision
 * flows through {@link #requireMembership}, which is re-resolved from the
 * database on each request.
 *
 * <p>The interface keeps its historical name so the hosted repository, which
 * shares this isolation engine, stays mergeable.
 */
public interface TenantIdentityApi {

    /**
     * Resolves credentials to an identity plus the workspace to land in.
     *
     * @return null when the email/password pair does not authenticate
     * @throws com.openvie.api.common.exception.custom.UnauthorizedException
     *             when the password matches but the account cannot sign in
     */
    AuthenticatedIdentity authenticate(String email, String password);

    IdentitySnapshot findUserById(UUID userId);

    /** True once setup has created the first account. */
    boolean accountExists();

    /** True when the workspace exists and is ACTIVE. */
    boolean isWorkspaceActive(UUID workspaceId);

    /**
     * What the public web client may offer: the setup form while no account
     * exists, then registration only if the organization enabled it.
     */
    RegistrationStatus registrationStatus();

    /**
     * The caller's effective authority inside one workspace.
     *
     * @throws com.openvie.api.common.exception.custom.UnauthorizedException
     *             when the user is not a member of that workspace, or the
     *             account or organization is not usable
     */
    MembershipSnapshot requireMembership(UUID userId, UUID workspaceId);

    /** Workspaces the user may switch into, default first. */
    List<WorkspaceSummary> listMemberships(UUID userId);

    /**
     * Self-registration, honored only while the organization enables it. The
     * new account joins the default workspace and every PUBLIC workspace.
     *
     * @throws com.openvie.api.common.exception.custom.ConflictException
     *             when self-registration is disabled or the email is taken
     */
    AcceptedAccount register(String email, String fullName, String passwordHash);

    /** Validates an invitation token without consuming it. */
    InvitationSnapshot validateInvitation(String rawToken);

    /** Consumes an invitation token and creates the account it targets. */
    AcceptedAccount acceptInvitation(String rawToken, String fullName, String passwordHash);

    /**
     * Resolves the organization owning an email for the SSO bridge.
     * Login emails are globally unique, so at most one organization matches.
     */
    Optional<UUID> findOrgIdByEmail(String email);

    /**
     * Links a pre-SSO password account to a Keycloak identity by
     * verified email. Published here so the auth module never reaches past the
     * tenant boundary (see {@code ModularMonolithArchitectureTest}).
     */
    SsoLinkResult linkSsoIdentity(UUID orgId, String keycloakSubject, String email, boolean emailVerified);

    /** Outcome of {@link #linkSsoIdentity}: who was linked and whether it just happened. */
    record SsoLinkResult(UUID userId, boolean newlyLinked) {}

    /**
     * Provisions the service-member identity backing a machine credential.
     * The account has an unusable password and one workspace membership.
     */
    IdentitySnapshot provisionServiceAccount(
            UUID orgId, UUID creatorId, UUID workspaceId, String workspaceRole, String displayName);

    /** Suspends the service-member identity behind a revoked machine credential. */
    void deactivateServiceAccount(UUID orgId, UUID serviceUserId, UUID actorId);

    record IdentitySnapshot(
            UUID userId,
            UUID orgId,
            String email,
            String fullName,
            OrgRole orgRole,
            String status,
            boolean mustChangePassword) {
    }

    /**
     * @param defaultWorkspaceId workspace to enter after login: the default
     *                           workspace, or the only one the user belongs to
     * @param defaultWorkspaceRole the user's role inside that workspace
     */
    record AuthenticatedIdentity(
            IdentitySnapshot identity,
            UUID defaultWorkspaceId,
            WorkspaceRole defaultWorkspaceRole) {
    }

    record MembershipSnapshot(
            UUID userId,
            UUID orgId,
            UUID workspaceId,
            OrgRole orgRole,
            WorkspaceRole workspaceRole,
            String status) {

        /** Organization owners act with admin authority wherever they belong. */
        public boolean isWorkspaceAdmin() {
            return workspaceRole == WorkspaceRole.WORKSPACE_ADMIN || orgRole == OrgRole.ORG_OWNER;
        }
    }

    record WorkspaceSummary(
            UUID workspaceId, String name, String slug, WorkspaceRole role, boolean isDefault) {
    }

    record InvitationSnapshot(
            String email,
            String organizationName,
            String workspaceName,
            WorkspaceRole role,
            LocalDateTime expiresAt) {
    }

    record AcceptedAccount(
            UUID userId,
            UUID orgId,
            UUID workspaceId,
            String email,
            String fullName,
            OrgRole orgRole,
            WorkspaceRole workspaceRole,
            String status,
            boolean mustChangePassword) {
    }

    /**
     * @param setupRequired no account exists yet; the web client shows the
     *                      one-time setup form
     * @param selfRegistrationAllowed accounts may be created by their owners
     *                               through the public register endpoint
     */
    record RegistrationStatus(boolean setupRequired, boolean selfRegistrationAllowed) {
    }
}
