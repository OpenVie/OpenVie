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

import type {
  AuthResponse,
  InvitationValidation,
  RegistrationStatus,
  WorkspaceSummary,
} from "@/types";
import { localizeErrorMessage } from "./localize-error";

export function getApiBase(): string {
  const canonical = process.env.NEXT_PUBLIC_API_BASE_URL || "/api/v1";
  if (typeof window === "undefined" && canonical.startsWith("/")) {
    const internal = process.env.API_INTERNAL_URL || "http://localhost:8080";
    return `${internal.replace(/\/$/, "")}${canonical.replace(/\/$/, "")}`;
  }
  return canonical.replace(/\/$/, "");
}

/**
 * Admin API base.
 *
 * Owner-only calls go through `/api/v1/admin/*` (aliased by the backend next
 * to the canonical paths). The gateway rate-limits this prefix independently;
 * Spring still enforces `ORG_OWNER` per request.
 */
export function getAdminApiBase(): string {
  return `${getApiBase()}/admin`;
}

type ApiErrorBody = {
  message?: string | string[];
};

class AuthApiFallbackError extends Error {
  constructor() {
    super("AUTH_API_FALLBACK");
    this.name = "AuthApiFallbackError";
  }
}

function parseErrorMessage(body: unknown): string | null {
  if (!body || typeof body !== "object") return null;
  const msg = (body as ApiErrorBody).message;
  if (typeof msg === "string") return msg;
  if (Array.isArray(msg)) return msg.join(" ");
  return null;
}

function authApiError(body: unknown, locale?: string): Error {
  const message = parseErrorMessage(body);
  return message ? new Error(localizeErrorMessage(message, locale)) : new AuthApiFallbackError();
}

export function authApiErrorMessage(error: unknown, fallback: string, locale?: string): string {
  if (error instanceof AuthApiFallbackError) return fallback;
  if (error instanceof Error) {
    const localized = localizeErrorMessage(error.message, locale);
    return localized || fallback;
  }
  return fallback;
}

async function parseJsonSafe(res: Response): Promise<unknown> {
  try {
    return await res.json();
  } catch {
    return null;
  }
}

function readCookie(name: string): string | null {
  if (typeof document === "undefined") return null;
  const prefix = `${name}=`;
  for (const part of document.cookie.split(";")) {
    const value = part.trim();
    if (value.startsWith(prefix)) return decodeURIComponent(value.slice(prefix.length));
  }
  return null;
}

/**
 * CSRF headers for the cookie-authenticated refresh/logout calls. The token
 * endpoint returns the same value as the readable XSRF-TOKEN cookie, so
 * cross-origin API deployments still work when the cookie is on another host.
 */
export async function csrfHeaders(): Promise<Record<string, string>> {
  let token = readCookie("XSRF-TOKEN");
  if (!token) {
    const res = await fetch(`${getApiBase()}/auth/csrf`, { credentials: "include" });
    const body = (await parseJsonSafe(res)) as { token?: unknown } | null;
    if (typeof body?.token === "string") token = body.token;
    token ??= readCookie("XSRF-TOKEN");
  }
  if (!token) throw new Error("CSRF token unavailable");
  return { "X-XSRF-TOKEN": token };
}

let refreshInFlight: Promise<AuthResponse> | null = null;

export async function refreshApi(): Promise<AuthResponse> {
  if (refreshInFlight) return refreshInFlight;

  refreshInFlight = (async () => {
    const res = await fetch(`${getApiBase()}/auth/refresh`, {
      method: "POST",
      headers: { "Content-Type": "application/json", ...(await csrfHeaders()) },
      credentials: "include",
    });
    const body = await parseJsonSafe(res);
    if (!res.ok) {
      throw authApiError(body);
    }
    return body as AuthResponse;
  })().finally(() => {
    refreshInFlight = null;
  });

  return refreshInFlight;
}

/** Password-only login; the response is a complete session or an error. */
export async function loginApi(payload: {
  email: string;
  password: string;
  rememberMe: boolean;
}): Promise<AuthResponse> {
  const res = await fetch(`${getApiBase()}/auth/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    credentials: "include",
    body: JSON.stringify(payload),
  });
  const body = await parseJsonSafe(res);
  if (!res.ok) {
    throw authApiError(body);
  }
  return body as AuthResponse;
}

/** Completes the public-client Authorization Code + PKCE flow. */
export async function ssoExchangeApi(payload: {
  code: string;
  codeVerifier: string;
  redirectUri: string;
  clientId: string;
}): Promise<AuthResponse> {
  const res = await fetch(`${getApiBase()}/auth/sso/exchange`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    credentials: "include",
    body: JSON.stringify(payload),
  });
  const body = await parseJsonSafe(res);
  if (!res.ok) throw authApiError(body);
  return body as AuthResponse;
}

export async function logoutApi(): Promise<void> {
  const res = await fetch(`${getApiBase()}/auth/logout`, {
    method: "POST",
    headers: await csrfHeaders(),
    credentials: "include",
  });
  if (!res.ok && res.status !== 204) {
    const body = await parseJsonSafe(res);
    throw authApiError(body);
  }
}

/** Workspaces the signed-in user belongs to. */
export async function listWorkspacesApi(
  accessToken: string,
): Promise<WorkspaceSummary[]> {
  const res = await fetch(`${getApiBase()}/auth/workspaces`, {
    headers: { Authorization: `Bearer ${accessToken}` },
    credentials: "include",
  });
  const body = await parseJsonSafe(res);
  if (!res.ok) throw authApiError(body);
  return body as WorkspaceSummary[];
}

/** Re-issues the session scoped to another workspace the caller belongs to. */
export async function switchWorkspaceApi(
  workspaceId: string,
  accessToken?: string | null,
): Promise<AuthResponse> {
  const headers: Record<string, string> = { "Content-Type": "application/json" };
  if (accessToken) {
    headers.Authorization = `Bearer ${accessToken}`;
  }
  const res = await fetch(`${getApiBase()}/auth/workspaces/switch`, {
    method: "POST",
    headers,
    credentials: "include",
    body: JSON.stringify({ workspaceId }),
  });
  const body = await parseJsonSafe(res);
  if (!res.ok) throw authApiError(body);
  return body as AuthResponse;
}

export async function changePasswordApi(
  accessToken: string,
  payload: { currentPassword: string; newPassword: string },
): Promise<void> {
  const res = await fetch(`${getApiBase()}/auth/change-password`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${accessToken}`,
    },
    credentials: "include",
    body: JSON.stringify(payload),
  });
  if (!res.ok) {
    const body = await parseJsonSafe(res);
    throw authApiError(body);
  }
}

/** Self-service signup while the organization allows it. */
export async function registerApi(payload: {
  email: string;
  fullName: string;
  password: string;
}): Promise<AuthResponse> {
  const res = await fetch(`${getApiBase()}/auth/register`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    credentials: "include",
    body: JSON.stringify(payload),
  });
  const body = await parseJsonSafe(res);
  if (!res.ok) throw authApiError(body);
  return body as AuthResponse;
}

export async function registrationStatusApi(): Promise<RegistrationStatus> {
  const res = await fetch(`${getApiBase()}/auth/registration-status`, {
    credentials: "include",
  });
  const body = await parseJsonSafe(res);
  if (!res.ok) throw authApiError(body);
  return body as RegistrationStatus;
}

/** One-time web setup: claims the installation and creates the owner. */
export async function setupApi(payload: {
  organizationName: string;
  fullName: string;
  email: string;
  password: string;
  allowSelfRegistration: boolean;
}): Promise<void> {
  const res = await fetch(`${getApiBase()}/setup`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });
  if (!res.ok) {
    const body = await parseJsonSafe(res);
    throw authApiError(body);
  }
}

export async function validateInvitationApi(token: string): Promise<InvitationValidation> {
  const params = new URLSearchParams({ token });
  const res = await fetch(`${getApiBase()}/auth/invitations/validate?${params.toString()}`, {
    credentials: "include",
  });
  const body = await parseJsonSafe(res);
  if (!res.ok) throw authApiError(body);
  return body as InvitationValidation;
}

export async function acceptInvitationApi(payload: {
  token: string;
  fullName: string;
  password: string;
}): Promise<AuthResponse> {
  const res = await fetch(`${getApiBase()}/auth/invitations/accept`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    credentials: "include",
    body: JSON.stringify(payload),
  });
  const body = await parseJsonSafe(res);
  if (!res.ok) throw authApiError(body);
  return body as AuthResponse;
}
